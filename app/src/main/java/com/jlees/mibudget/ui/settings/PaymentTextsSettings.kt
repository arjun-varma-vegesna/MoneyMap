// Settings › Budget › Payment Texts: reading bank and payment texts on the phone (off until asked for).
package com.jlees.mibudget.ui.settings

import com.jlees.mibudget.ui.common.Sym

fun paymentTextsSection(c: SettingsCtx): SettingsSection =
    SettingsSection("texts", "Payment Texts", Sym.Sms, "How payment texts become purchases", listOf(
        SettingsRow("Read Payment Texts", "sms messages texts upi bank alerts read import automatic") {
            // turning it on asks first (mi. Budget's question, then Android's); off stops all reading at once
            val ask = com.jlees.mibudget.ui.sms.rememberSmsAsk { c.set { it.copy(readPaymentTexts = true) } }
            SwitchItem(Sym.Sms, "Read Payment Texts", "Find bank and payment texts on this phone. Nothing leaves it.", c.s.readPaymentTexts) { on ->
                if (on) ask() else c.set { it.copy(readPaymentTexts = false) }
            }
        },
    ))
