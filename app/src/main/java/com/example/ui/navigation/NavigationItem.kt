package com.example.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.People
import androidx.compose.ui.graphics.vector.ImageVector

enum class NavigationItem(
    val title: String,
    val icon: ImageVector,
    val testTag: String
) {
    DASHBOARD("Dashboard", Icons.Default.Dashboard, "nav_dashboard"),
    MEMBERS("Members", Icons.Default.People, "nav_members"),
    LOANS("Loans", Icons.Default.AccountBalance, "nav_loans"),
    TRANSACTIONS("Transactions", Icons.AutoMirrored.Filled.ReceiptLong, "nav_transactions"),
    REPORTS("Reports", Icons.Default.Assessment, "nav_reports")
}
