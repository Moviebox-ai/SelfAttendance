package com.aaryo.selfattendance.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aaryo.selfattendance.R
import com.aaryo.selfattendance.data.model.SalaryReceiptEntity
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SummaryEmerald = Color(0xFF059669)
private val SummaryEmeraldDark = Color(0xFF065F46)
private val ReceiptDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.getDefault())

@Composable
fun MonthlySummaryCard(
    present: Int,
    half: Int,
    absent: Int,
    holiday: Int = 0,
    overtime: Double,
    salary: Double,
    perDay: Double = 0.0,
    perHour: Double = 0.0,
    currencySymbol: String = "₹",
    salaryReceipt: SalaryReceiptEntity? = null,
    onSalaryReceivedClick: (() -> Unit)? = null
) {
    val isReceived = salaryReceipt?.isReceived == true

    Card(
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp)
            .testTag("monthly_summary_card")
    ) {
        Box(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Text(
                    text = stringResource(R.string.calendar_monthly_summary),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Attendance row (4 columns)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SummaryItem(
                        title = stringResource(R.string.dashboard_present),
                        value = present.toString(),
                        color = Color(0xFF00C853)
                    )

                    SummaryItem(
                        title = stringResource(R.string.dashboard_half_day),
                        value = half.toString(),
                        color = Color(0xFFFFB300)
                    )

                    SummaryItem(
                        title = stringResource(R.string.dashboard_holiday),
                        value = holiday.toString(),
                        color = Color(0xFF7C4DFF)
                    )

                    SummaryItem(
                        title = stringResource(R.string.dashboard_absent),
                        value = absent.toString(),
                        color = Color(0xFFE53935)
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Salary + Overtime row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SummaryItem(
                        title = stringResource(R.string.dashboard_overtime),
                        value = "${overtime.toInt()}h",
                        color = Color(0xFF1565C0)
                    )

                    SummaryItem(
                        title = stringResource(R.string.summary_salary),
                        value = "$currencySymbol ${salary.toInt()}",
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Per Day + Per Hour row (30-days formula)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SummaryItem(
                        title = stringResource(R.string.summary_per_day),
                        value = "$currencySymbol ${"%.0f".format(perDay)}",
                        color = Color(0xFF00C853)
                    )

                    SummaryItem(
                        title = stringResource(R.string.summary_per_hour),
                        value = "$currencySymbol ${"%.2f".format(perHour)}",
                        color = Color(0xFFFFB300)
                    )
                }

                if (onSalaryReceivedClick != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    if (isReceived && salaryReceipt != null) {
                        val formattedDate = remember(salaryReceipt.receivedDate) {
                            runCatching {
                                LocalDate.parse(salaryReceipt.receivedDate).format(ReceiptDateFormatter)
                            }.getOrDefault(salaryReceipt.receivedDate)
                        }
                        val formattedAmount = "$currencySymbol${formatSalaryInput(salaryReceipt.receivedAmount)}"

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = SummaryEmerald.copy(alpha = 0.10f),
                            border = BorderStroke(1.dp, SummaryEmerald.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = SummaryEmerald,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.salary_received_summary_caption,
                                            formattedAmount,
                                            formattedDate
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SummaryEmeraldDark
                                    )
                                }

                                TextButton(
                                    onClick = onSalaryReceivedClick,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("edit_salary_receipt_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = stringResource(R.string.salary_received_edit_action),
                                        tint = SummaryEmeraldDark,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.salary_received_edit_action),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = SummaryEmeraldDark
                                    )
                                }
                            }
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onSalaryReceivedClick,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = SummaryEmerald.copy(alpha = 0.14f),
                                contentColor = SummaryEmeraldDark
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("mark_salary_received_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = SummaryEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.salary_received_mark_action),
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }

            // Premium diagonal "✓ Received" stamp centered OVER the Monthly Summary card
            if (isReceived && salaryReceipt != null) {
                SalaryReceivedStamp(
                    animateKey = "${salaryReceipt.id}_${salaryReceipt.updatedAt}",
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(bottom = 26.dp)
                )
            }
        }
    }
}

@Composable
fun SummaryItem(
    title: String,
    value: String,
    color: Color
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, CircleShape)
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium
        )

        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall
        )
    }
}