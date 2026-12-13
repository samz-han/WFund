package com.example.util

object ReportPdfSpecProvider {

    val memberStatementColumns = listOf(
        PdfColumnSpec(0.13f, alignRight = false), // Date
        PdfColumnSpec(0.15f, alignRight = false), // Type
        PdfColumnSpec(0.25f, alignRight = false), // Description
        PdfColumnSpec(0.12f, alignRight = false), // Method
        PdfColumnSpec(0.15f, alignRight = true),  // Amount
        PdfColumnSpec(0.20f, alignRight = true)   // Balance
    )

    fun columnsForReport(reportId: Int): List<PdfColumnSpec> = when (reportId) {
        1 -> listOf( // Monthly collection: Member Name, Phone, Monthly Due, Amount Paid, Status
            PdfColumnSpec(0.28f, alignRight = false),
            PdfColumnSpec(0.20f, alignRight = false),
            PdfColumnSpec(0.19f, alignRight = true),
            PdfColumnSpec(0.19f, alignRight = true),
            PdfColumnSpec(0.14f, alignRight = false)
        )
        2 -> listOf( // Paid & unpaid: Member Name, Status, Amount Paid, Remaining, Phone
            PdfColumnSpec(0.28f, alignRight = false),
            PdfColumnSpec(0.14f, alignRight = false),
            PdfColumnSpec(0.19f, alignRight = true),
            PdfColumnSpec(0.19f, alignRight = true),
            PdfColumnSpec(0.20f, alignRight = false)
        )
        3 -> listOf( // Active loans: Member, Loan Amount, Repaid, Balance, Installment
            PdfColumnSpec(0.28f, alignRight = false),
            PdfColumnSpec(0.18f, alignRight = true),
            PdfColumnSpec(0.18f, alignRight = true),
            PdfColumnSpec(0.18f, alignRight = true),
            PdfColumnSpec(0.18f, alignRight = true)
        )
        4 -> listOf( // Completed loans: Member, Loan Amount, Disbursed Date, Payment Method, Status
            PdfColumnSpec(0.28f, alignRight = false),
            PdfColumnSpec(0.19f, alignRight = true),
            PdfColumnSpec(0.18f, alignRight = false),
            PdfColumnSpec(0.20f, alignRight = false),
            PdfColumnSpec(0.15f, alignRight = false)
        )
        5 -> listOf( // Outstanding loans: Member, Outstanding, Duration, Reason, Phone
            PdfColumnSpec(0.24f, alignRight = false),
            PdfColumnSpec(0.19f, alignRight = true),
            PdfColumnSpec(0.13f, alignRight = false),
            PdfColumnSpec(0.24f, alignRight = false),
            PdfColumnSpec(0.20f, alignRight = false)
        )
        6 -> listOf( // Transaction Ledger: Date 14%, Type 20%, Amount 16% right, Method 14%, Description 36%
            PdfColumnSpec(0.14f, alignRight = false),
            PdfColumnSpec(0.20f, alignRight = false),
            PdfColumnSpec(0.16f, alignRight = true),
            PdfColumnSpec(0.14f, alignRight = false),
            PdfColumnSpec(0.36f, alignRight = false)
        )
        7 -> listOf( // Cash Balance: Date, Type, Amount, Description
            PdfColumnSpec(0.15f, alignRight = false),
            PdfColumnSpec(0.23f, alignRight = false),
            PdfColumnSpec(0.18f, alignRight = true),
            PdfColumnSpec(0.44f, alignRight = false)
        )
        8 -> listOf( // Bank Balance: Date, Type, Amount, Method, Description
            PdfColumnSpec(0.14f, alignRight = false),
            PdfColumnSpec(0.20f, alignRight = false),
            PdfColumnSpec(0.16f, alignRight = true),
            PdfColumnSpec(0.14f, alignRight = false),
            PdfColumnSpec(0.36f, alignRight = false)
        )
        9 -> listOf( // Monthly Financial Summary: Metric / Account, Value / Count
            PdfColumnSpec(0.60f, alignRight = false),
            PdfColumnSpec(0.40f, alignRight = true)
        )
        else -> listOf( // 10. Member Register: Name, Phone, CNIC, Monthly, Status, Joining
            PdfColumnSpec(0.22f, alignRight = false),
            PdfColumnSpec(0.17f, alignRight = false),
            PdfColumnSpec(0.20f, alignRight = false),
            PdfColumnSpec(0.14f, alignRight = true),
            PdfColumnSpec(0.12f, alignRight = false),
            PdfColumnSpec(0.15f, alignRight = false)
        )
    }
}
