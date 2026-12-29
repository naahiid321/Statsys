package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.*
import com.example.ui.ActiveWindow

@Composable
fun DashboardView(
    dataset: Dataset,
    outputs: List<OutputItem>,
    isDark: Boolean,
    onQuickAction: (String) -> Unit,
    onSwitchWindow: (ActiveWindow) -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (isDark) Color(0xFF09090B) else Color(0xFFF8FAFC)
    val cardBg = if (isDark) Color(0xFF141417) else Color.White
    val cardBorder = if (isDark) Color(0xFF27272A) else Color(0xFFE2E8F0)
    val textPrimary = if (isDark) Color(0xFFF4F4F5) else Color(0xFF0F172A)
    val textSecondary = if (isDark) Color(0xFFA1A1AA) else Color(0xFF64748B)

    val numVars = dataset.variables.count { it.type == VariableType.NUMERIC }
    val stringVars = dataset.variables.count { it.type == VariableType.STRING }
    val totalCells = dataset.rowCount * dataset.variables.size
    val filledCells = dataset.rows.sumOf { r -> r.count { it.isNotBlank() } }
    val completenessPct = if (totalCells > 0) ((filledCells.toDouble() / totalCells) * 100).toInt() else 100

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
            .padding(16.dp)
            .testTag("dashboard_view"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Header Banner
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (isDark) Color(0xFF182234) else Color(0xFFEFF6FF),
                        RoundedCornerShape(8.dp)
                    )
                    .border(
                        1.dp,
                        if (isDark) Color(0xFF2563EB) else Color(0xFFBFDBFE),
                        RoundedCornerShape(8.dp)
                    )
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Statsys Analytics Dashboard",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) Color(0xFF93C5FD) else Color(0xFF1E40AF)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Active Dataset: ${dataset.name}",
                        fontSize = 12.5.sp,
                        color = textSecondary
                    )
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (isDark) Color(0xFF1E3A8A) else Color(0xFFDBEAFE),
                    modifier = Modifier.padding(start = 8.dp)
                ) {
                    Text(
                        text = "SPSS Engine v28",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDark) Color(0xFF93C5FD) else Color(0xFF1D4ED8),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // 2. Metrics 4-Pack
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricCard(
                    title = "Total Cases",
                    value = "${dataset.rowCount}",
                    subtitle = "N rows",
                    icon = Icons.Default.Groups,
                    tint = Color(0xFF3B82F6),
                    isDark = isDark,
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    title = "Variables",
                    value = "${dataset.variables.size}",
                    subtitle = "$numVars scale / $stringVars nominal",
                    icon = Icons.Default.ViewColumn,
                    tint = Color(0xFF10B981),
                    isDark = isDark,
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    title = "Data Quality",
                    value = "$completenessPct%",
                    subtitle = "Valid cells",
                    icon = Icons.Default.CheckCircle,
                    tint = Color(0xFF8B5CF6),
                    isDark = isDark,
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    title = "Outputs",
                    value = "${outputs.size}",
                    subtitle = "Generated results",
                    icon = Icons.AutoMirrored.Filled.TrendingUp,
                    tint = Color(0xFFF59E0B),
                    isDark = isDark,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 3. Quick Action Procedures
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = cardBg),
                shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Quick Statistical Procedures",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = textPrimary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickProcedureButton("Descriptives", Icons.Default.Calculate, isDark, Modifier.weight(1f)) {
                            onQuickAction("ANALYZE_DESCRIPTIVES")
                        }
                        QuickProcedureButton("Frequencies", Icons.Default.BarChart, isDark, Modifier.weight(1f)) {
                            onQuickAction("ANALYZE_FREQUENCIES")
                        }
                        QuickProcedureButton("Explore", Icons.Default.Search, isDark, Modifier.weight(1f)) {
                            onQuickAction("ANALYZE_EXPLORE")
                        }
                        QuickProcedureButton("Crosstabs", Icons.Default.GridOn, isDark, Modifier.weight(1f)) {
                            onQuickAction("ANALYZE_CROSSTABS")
                        }
                        QuickProcedureButton("Histogram", Icons.Default.Leaderboard, isDark, Modifier.weight(1f)) {
                            onQuickAction("GRAPH_HISTOGRAM")
                        }
                    }
                }
            }
        }

        // 4. Variables Dictionary Snapshot
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = cardBg),
                shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Variable Definitions (${dataset.variables.size})",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = textPrimary
                        )
                        TextButton(onClick = { onSwitchWindow(ActiveWindow.VARIABLE_VIEW) }) {
                            Text("Open Variable View", fontSize = 12.sp)
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(14.dp))
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    val previewVars = dataset.variables.take(6)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        previewVars.forEach { v ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (isDark) Color(0xFF1C1C20) else Color(0xFFF1F5F9),
                                        RoundedCornerShape(4.dp)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val icon = when (v.measure) {
                                        MeasureType.SCALE -> Icons.Default.LinearScale
                                        MeasureType.ORDINAL -> Icons.Default.FormatListNumbered
                                        MeasureType.NOMINAL -> Icons.Default.Category
                                    }
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (v.type == VariableType.NUMERIC) Color(0xFF38BDF8) else Color(0xFF34D399),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = v.name,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.5.sp,
                                        color = textPrimary
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = v.type.name,
                                        fontSize = 11.sp,
                                        color = textSecondary
                                    )
                                    Text(
                                        text = v.measure.name,
                                        fontSize = 11.sp,
                                        color = textSecondary
                                    )
                                    if (v.label.isNotBlank()) {
                                        Text(
                                            text = v.label,
                                            fontSize = 11.sp,
                                            color = textSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Recent Output Log
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = cardBg),
                shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Output Log (${outputs.size} items)",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = textPrimary
                        )
                        TextButton(onClick = { onSwitchWindow(ActiveWindow.OUTPUT) }) {
                            Text("View All Outputs", fontSize = 12.sp)
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(14.dp))
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (outputs.isEmpty()) {
                        Text(
                            text = "No outputs generated yet. Choose an analysis procedure to run tests.",
                            fontSize = 12.sp,
                            color = textSecondary,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            outputs.take(4).forEach { out ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (isDark) Color(0xFF1C1C20) else Color(0xFFF8FAFC),
                                            RoundedCornerShape(4.dp)
                                        )
                                        .clickable { onSwitchWindow(ActiveWindow.OUTPUT) }
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (out is ChartOutput) Icons.Default.InsertChart else Icons.Default.TableChart,
                                        contentDescription = null,
                                        tint = Color(0xFF2563EB),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = out.title,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = textPrimary
                                        )
                                        Text(
                                            text = out.commandSyntax,
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = textSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val bg = if (isDark) Color(0xFF141417) else Color.White
    val borderCol = if (isDark) Color(0xFF27272A) else Color(0xFFE2E8F0)
    val textPrimary = if (isDark) Color(0xFFF4F4F5) else Color(0xFF0F172A)
    val textSecondary = if (isDark) Color(0xFFA1A1AA) else Color(0xFF64748B)

    Card(
        colors = CardDefaults.cardColors(containerColor = bg),
        shape = RoundedCornerShape(6.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, borderCol),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = 11.sp,
                    color = textSecondary,
                    maxLines = 1
                )
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(tint.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = textPrimary
            )
            Text(
                text = subtitle,
                fontSize = 10.sp,
                color = textSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun QuickProcedureButton(
    label: String,
    icon: ImageVector,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(34.dp),
        shape = RoundedCornerShape(4.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = if (isDark) Color(0xFF60A5FA) else Color(0xFF1D4ED8)
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(13.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(text = label, fontSize = 11.sp, maxLines = 1)
        }
    }
}
