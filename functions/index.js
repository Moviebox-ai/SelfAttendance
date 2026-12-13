const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore, FieldValue, Timestamp } = require("firebase-admin/firestore");

// Initialize Firebase Admin SDK
initializeApp();
const db = getFirestore();

const TRIAL_COLLECTION = "businessTrials";
const USERS_COLLECTION = "users";
const TRIAL_DURATION_DAYS = 7;
const TRIAL_DURATION_MS = TRIAL_DURATION_DAYS * 24 * 60 * 60 * 1000;

// Server-side per-UID sliding-window rate limiter (12 calls / 60s)
// plus write-throttle so repeated pings don't churn Firestore writes.
const RATE_LIMIT_WINDOW_MS = 60 * 1000;
const RATE_LIMIT_MAX_CALLS = 12;
const VERIFY_PING_MIN_INTERVAL_MS = 60 * 1000;
const uidCallTimestamps = new Map();

function enforceServerRateLimit(uid, nowMs) {
  const cutoff = nowMs - RATE_LIMIT_WINDOW_MS;
  const recent = (uidCallTimestamps.get(uid) || []).filter((ts) => ts > cutoff);
  if (recent.length >= RATE_LIMIT_MAX_CALLS) {
    const oldest = recent[0];
    const retryAfterSec = Math.max(1, Math.ceil((oldest + RATE_LIMIT_WINDOW_MS - nowMs) / 1000));
    throw new HttpsError(
      "resource-exhausted",
      `Too many verification requests. Please wait ${retryAfterSec} seconds and try again.`
    );
  }
  recent.push(nowMs);
  uidCallTimestamps.set(uid, recent);
  // Bounded memory hygiene for long-lived instances
  if (uidCallTimestamps.size > 5000) {
    for (const [key, list] of uidCallTimestamps.entries()) {
      if (!list.length || list[list.length - 1] <= cutoff) {
        uidCallTimestamps.delete(key);
      }
    }
  }
}

/**
 * verifyUserTrial - Firebase Cloud Function (Callable)
 *
 * Verifies and anchors the 7-day Business Mode free trial strictly on the server
 * based on the caller's unique User ID (UID) stored in Firestore.
 *
 * Why this is essential:
 * - Prevents trial reset after app uninstall/reinstall.
 * - Prevents client-side clock tampering (always uses server clock).
 * - Binds the trial start date permanently to the unique User ID in Firestore.
 * - Guarantees that even if local cache or device storage is wiped, the server
 *   evaluates the true elapsed days and remaining days accurately.
 */
exports.verifyUserTrial = onCall(
  {
    cors: true,
    region: "us-central1",
  },
  async (request) => {
    // 1. Enforce Authentication
    if (!request.auth || !request.auth.uid) {
      throw new HttpsError(
        "unauthenticated",
        "User must be authenticated with Firebase to verify business trial."
      );
    }

    const uid = request.auth.uid;
    const email = request.auth.token.email || null;
    const rawDeviceFp = typeof request.data?.deviceFingerprint === "string"
      ? request.data.deviceFingerprint.trim()
      : "";
    const deviceFingerprint = /^[a-fA-F0-9]{16,128}$/.test(rawDeviceFp) ? rawDeviceFp : null;
    const nowServerTimeMs = Date.now();

    // 2. Enforce server-side per-UID rate limit
    enforceServerRateLimit(uid, nowServerTimeMs);

    console.log(`[verifyUserTrial] Checking trial for UID: ${uid}`);

    try {
      const trialDocRef = db.collection(TRIAL_COLLECTION).doc(uid);
      const userDocRef = db.collection(USERS_COLLECTION).doc(uid);
      const devDocRef = deviceFingerprint
        ? db.collection(TRIAL_COLLECTION).doc(`dev_${deviceFingerprint}`)
        : null;
      const emailDocRef = email
        ? db.collection(TRIAL_COLLECTION).doc(`email_${hashEmail(email)}`)
        : null;

      // Check all anchors in parallel (Admin SDK bypasses owner-only client rules safely)
      const [trialSnap, userSnap, devSnap, emailSnap] = await Promise.all([
        trialDocRef.get(),
        userDocRef.get(),
        devDocRef ? devDocRef.get() : Promise.resolve(null),
        emailDocRef ? emailDocRef.get() : Promise.resolve(null),
      ]);

      const MIN_VALID_TS = 1577836800000; // 2020-01-01
      const candidates = [];

      if (trialSnap && trialSnap.exists) {
        const ts = convertToMillis(trialSnap.data().trialStartTime);
        if (ts && ts > MIN_VALID_TS) candidates.push(ts);
      }
      if (userSnap && userSnap.exists) {
        const ts = convertToMillis(userSnap.data().businessTrialStartTime);
        if (ts && ts > MIN_VALID_TS) candidates.push(ts);
      }
      if (devSnap && devSnap.exists) {
        const ts = convertToMillis(devSnap.data().trialStartTime);
        if (ts && ts > MIN_VALID_TS) candidates.push(ts);
      }
      if (emailSnap && emailSnap.exists) {
        const ts = convertToMillis(emailSnap.data().trialStartTime);
        if (ts && ts > MIN_VALID_TS) candidates.push(ts);
      }

      const existingRecordFound = candidates.length > 0;
      const trialStartTimeMs = existingRecordFound ? Math.min(...candidates) : nowServerTimeMs;
      const anchorTimestamp = Timestamp.fromMillis(trialStartTimeMs);

      const batch = db.batch();
      let hasBatchWrites = false;

      const buildAnchorPayload = (includeEmail) => ({
        uid: uid,
        email: includeEmail ? (email || "") : "",
        trialStartTime: anchorTimestamp,
        createdAt: anchorTimestamp,
        trialDurationDays: TRIAL_DURATION_DAYS,
        status: (nowServerTimeMs - trialStartTimeMs) < TRIAL_DURATION_MS ? "active" : "expired",
        verifiedBy: "firebase_cloud_function",
        lastVerifiedAt: Timestamp.fromMillis(nowServerTimeMs),
      });

      // Create any missing anchor so future installs/account switches enforce the earliest start time
      if (!trialSnap || !trialSnap.exists) {
        batch.set(trialDocRef, buildAnchorPayload(true), { merge: true });
        hasBatchWrites = true;
      }
      if (devDocRef && (!devSnap || !devSnap.exists)) {
        batch.set(devDocRef, buildAnchorPayload(false), { merge: true });
        hasBatchWrites = true;
      }
      if (emailDocRef && (!emailSnap || !emailSnap.exists)) {
        batch.set(emailDocRef, buildAnchorPayload(true), { merge: true });
        hasBatchWrites = true;
      }
      if (userSnap && userSnap.exists && !userSnap.data().businessTrialStartTime) {
        batch.set(
          userDocRef,
          {
            businessTrialStartTime: anchorTimestamp,
            lastTrialCheckAt: Timestamp.fromMillis(nowServerTimeMs),
          },
          { merge: true }
        );
        hasBatchWrites = true;
      }

      if (hasBatchWrites) {
        await batch.commit();
        console.log(`[verifyUserTrial] Anchored trial for UID: ${uid} starting at ${trialStartTimeMs}`);
      } else {
        // Throttle lastVerifiedAt writes to at most once per minute per UID
        const lastVerifiedMs = trialSnap.exists
          ? convertToMillis(trialSnap.data().lastVerifiedAt)
          : null;
        const shouldPing = !lastVerifiedMs || (nowServerTimeMs - lastVerifiedMs) >= VERIFY_PING_MIN_INTERVAL_MS;
        if (shouldPing) {
          try {
            await trialDocRef.set(
              {
                lastVerifiedAt: Timestamp.fromMillis(nowServerTimeMs),
              },
              { merge: true }
            );
          } catch (pingErr) {
            console.warn("[verifyUserTrial] Failed to update lastVerifiedAt:", pingErr.message);
          }
        }
      }

      // Compute trial status strictly based on server time
      const diffMs = Math.max(0, nowServerTimeMs - trialStartTimeMs);
      const daysElapsed = Math.floor(diffMs / (24 * 60 * 60 * 1000));
      const remainingDays = Math.max(0, TRIAL_DURATION_DAYS - daysElapsed);
      const trialExpiryTimeMs = trialStartTimeMs + TRIAL_DURATION_MS;
      const isTrialActive = daysElapsed < TRIAL_DURATION_DAYS && nowServerTimeMs < trialExpiryTimeMs;

      return {
        success: true,
        uid: uid,
        trialStartTime: trialStartTimeMs,
        trialExpiryTime: trialExpiryTimeMs,
        serverTime: nowServerTimeMs,
        isTrialActive: isTrialActive,
        remainingDays: remainingDays,
        elapsedDays: daysElapsed,
        trialDurationDays: TRIAL_DURATION_DAYS,
        existingRecordFound: existingRecordFound,
        verifiedByServer: true,
      };
    } catch (error) {
      console.error(`[verifyUserTrial] Error verifying trial for UID ${uid}:`, error);
      if (error instanceof HttpsError) {
        throw error;
      }
      throw new HttpsError("internal", `Failed to verify business trial: ${error.message}`);
    }
  }
);

/**
 * Helper: Normalizes and hashes email to prevent dot and plus-tag aliasing
 */
function hashEmail(email) {
  const crypto = require("crypto");
  const cleaned = email.trim().toLowerCase();
  const [localPart, domain] = cleaned.split("@", 2);
  let normalized = cleaned;
  if (domain === "gmail.com" || domain === "googlemail.com") {
    const baseLocal = localPart.split("+")[0].replace(/\./g, "");
    normalized = `${baseLocal}@gmail.com`;
  }
  return crypto.createHash("sha256").update(normalized).digest("hex");
}

/**
 * Helper: Converts Firestore Timestamp, Date, or numeric millisecond to Long ms
 */
function convertToMillis(timestampObj) {
  if (!timestampObj) return null;
  if (typeof timestampObj.toMillis === "function") {
    return timestampObj.toMillis();
  }
  if (typeof timestampObj.toDate === "function") {
    return timestampObj.toDate().getTime();
  }
  if (typeof timestampObj === "number") {
    return timestampObj;
  }
  if (timestampObj._seconds !== undefined) {
    return timestampObj._seconds * 1000 + Math.floor((timestampObj._nanoseconds || 0) / 1000000);
  }
  return null;
}
