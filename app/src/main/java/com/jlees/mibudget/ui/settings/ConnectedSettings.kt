// Settings › Connected: cloud backups, AI Financial Advisor, and email transaction syncing.
package com.jlees.mibudget.ui.settings

import com.jlees.mibudget.ui.common.Sym

fun connectedSection(c: SettingsCtx): SettingsSection = SettingsSection(
    id = "connected",
    title = "Connected",
    icon = Sym.Cloud,
    summary = "Cloud backup, AI advisor, email",
    rows = listOf(
        SettingsHeading("Cloud Backup"),
        SettingsRow("Google Drive & OneDrive", "cloud backup google drive onedrive sync restore oauth") {
            LinkItem(Sym.Cloud, "Google Drive & OneDrive", "Back up and restore in your visible \"MoneyMap Backups\" folder", onClick = c.openCloudBackup)
        },
        SettingsHeading("AI & Email"),
        SettingsRow("AI Financial Advisor", "ai advisor gemini groq openrouter free emi loan spending cards") {
            LinkItem(Sym.AutoAwesome, "AI Financial Advisor", "Analyze incomes, loans, EMIs, spending & cards with free AI models", onClick = c.openAiAdvisor)
        },
        SettingsRow("Email Transactions", "email gmail zoho mail transactions import bank alerts") {
            LinkItem(Sym.ReceiptLong, "Email Transactions", "Read bank and card transactions from Gmail and Zoho Mail", onClick = c.openEmailTransactions)
        },
    ),
)
