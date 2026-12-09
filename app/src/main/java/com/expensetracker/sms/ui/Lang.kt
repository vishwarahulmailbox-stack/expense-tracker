package com.expensetracker.sms.ui

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/** App language, "en" or "hi" (Settings → Language). Changing it redraws every label. */
object AppLang {
    val code = androidx.compose.runtime.mutableStateOf("en")
    fun init(ctx: android.content.Context) {
        code.value = ctx.getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE).getString("lang", "en") ?: "en"
    }
    fun set(ctx: android.content.Context, c: String) {
        code.value = c
        ctx.getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE).edit().putString("lang", c).apply()
    }
}

/**
 * Hindi for the app's fixed labels. Every Text in the UI goes through [tr], so a label shows in
 * Hindi when it is in this list; amounts, names and anything not listed stay as they are.
 */
object Hindi {
    val words: Map<String, String> = mapOf(
        // Tabs and titles
        "Home" to "होम", "Transactions" to "लेन-देन", "Bills" to "बिल", "Accounts" to "खाते", "Budgets" to "बजट",
        "Settings" to "सेटिंग्स", "Trends" to "ट्रेंड", "Search" to "खोजें", "Subscriptions" to "सब्सक्रिप्शन", "Merchant" to "दुकान",
        "Recap" to "सारांश", "Categories" to "कैटेगरी", "Merchants" to "दुकानें", "Overview" to "ओवरव्यू", "Payments" to "भुगतान",
        // Home
        "This month" to "इस महीने", "You spent" to "आपने खर्च किए", "Spent" to "खर्च", "Budget" to "बजट", "Income" to "आमदनी",
        "Money in" to "आया पैसा", "Money out" to "गया पैसा", "Daily spending" to "रोज़ का खर्च", "Daily average" to "रोज़ का औसत",
        "Daily avg" to "रोज़ औसत", "Breakdown" to "बँटवारा", "Where it went" to "पैसा कहाँ गया", "Recent" to "हाल के",
        "See all" to "सभी देखें", "Upcoming bills" to "आने वाले बिल", "Today" to "आज", "Biggest payment" to "सबसे बड़ा भुगतान",
        "Biggest" to "सबसे बड़ा", "No-spend days" to "बिना खर्च के दिन", "Savings rate" to "बचत दर", "Monthly average" to "महीने का औसत",
        "Income is hidden" to "आमदनी छिपी है", "Income · locked" to "आमदनी · लॉक", "Refund & cashback" to "रिफंड और कैशबैक",
        "No spending yet" to "अभी कोई खर्च नहीं", "No spending this month" to "इस महीने कोई खर्च नहीं", "Most visited" to "सबसे ज़्यादा",
        "Previous month" to "पिछला महीना", "Next month" to "अगला महीना", "All accounts" to "सभी खाते", "All accounts ▾" to "सभी खाते ▾",
        // Transactions
        "Expenses" to "खर्च", "Expense" to "खर्च", "All" to "सभी", "Income by account" to "खाते के हिसाब से आमदनी",
        "No transactions this month." to "इस महीने कोई लेन-देन नहीं।", "No transactions yet" to "अभी कोई लेन-देन नहीं",
        "No income this month" to "इस महीने कोई आमदनी नहीं", "Export" to "एक्सपोर्ट", "Categorise" to "कैटेगरी लगाएँ",
        "Transactions this month" to "इस महीने के लेन-देन", "Total spent" to "कुल खर्च", "Excluded" to "गिना नहीं गया",
        // Editor / add
        "Add transaction" to "लेन-देन जोड़ें", "Add expense" to "खर्च जोड़ें", "Add income" to "आमदनी जोड़ें", "Paid to" to "किसे दिया",
        "Received from" to "किससे मिला", "Category" to "कैटेगरी", "Note" to "नोट", "Tags" to "टैग", "Note (optional)" to "नोट (ज़रूरी नहीं)",
        "Add a note (optional)" to "नोट लिखें (ज़रूरी नहीं)", "Exclude from totals" to "कुल में न गिनें", "Original SMS" to "असली SMS",
        "Paid in cash" to "कैश में दिया", "Comes out of your cash in hand" to "हाथ के कैश से घटेगा", "Split into categories…" to "कैटेगरी में बाँटें…",
        "Split" to "बाँटें", "Apply this category to past and future payments" to "पुराने और आगे के भुगतानों पर भी लगाएँ",
        "For refunds, duplicates or reimbursements" to "रिफंड, डुप्लिकेट या वापस मिलने वाले पैसे के लिए",
        "Changes are saved automatically" to "बदलाव अपने-आप सेव होते हैं", "Category picked by AI" to "AI ने कैटेगरी चुनी",
        // Budgets & goals
        "Monthly budget" to "महीने का बजट", "Category limits" to "कैटेगरी लिमिट", "No limit set" to "लिमिट नहीं लगी",
        "Add category limit" to "कैटेगरी लिमिट जोड़ें", "Set budget" to "बजट लगाएँ", "Save budget" to "बजट सेव करें", "Set" to "लगाएँ",
        "Monthly limit" to "महीने की लिमिट", "One limit for all your spending" to "सारे खर्च के लिए एक लिमिट",
        "Carry over what's left" to "बचा हुआ आगे ले जाएँ", "Unspent budget from last month is added to this month" to "पिछले महीने का बचा बजट इस महीने में जुड़ेगा",
        "Saving goals" to "बचत के लक्ष्य", "Save for something" to "किसी चीज़ के लिए बचाएँ", "New saving goal" to "नया बचत लक्ष्य",
        "Edit goal" to "लक्ष्य बदलें", "Goal" to "लक्ष्य", "Target amount" to "लक्ष्य रकम", "Add money" to "पैसे जोड़ें", "Reached!" to "पूरा हुआ!",
        "In how many months? (optional)" to "कितने महीनों में? (ज़रूरी नहीं)",
        // Accounts
        "Net worth" to "कुल संपत्ति", "You have" to "आपके पास", "You owe" to "आप पर बकाया", "Bank accounts" to "बैंक खाते",
        "Bank balance" to "बैंक बैलेंस", "Card spends" to "कार्ड खर्च", "Credit cards" to "क्रेडिट कार्ड", "Balance" to "बैलेंस",
        "Debit cards & wallets" to "डेबिट कार्ड और वॉलेट", "Cash in hand" to "हाथ में कैश", "Amount owed" to "बकाया रकम",
        "Available limit" to "उपलब्ध लिमिट", "No accounts yet" to "अभी कोई खाता नहीं", "Hide from Accounts" to "खातों से छिपाएँ", "Unhide" to "दिखाएँ",
        "Used for net worth · tap to change" to "कुल संपत्ति में गिना जाता है · बदलने के लिए टैप करें",
        // Bills
        "Pay now" to "अभी भरें", "Pay" to "भरें", "Paid" to "भरा", "Mark paid" to "भरा हुआ मार्क करें", "Marked as paid" to "भरा हुआ मार्क किया",
        "Due today" to "आज देय", "Due tomorrow" to "कल देय", "Due soon" to "जल्द देय", "Autopay" to "ऑटोपे", "Add bill" to "बिल जोड़ें",
        "No upcoming bills" to "कोई आने वाला बिल नहीं", "Nothing overdue" to "कुछ भी बकाया नहीं", "List" to "सूची", "Calendar" to "कैलेंडर",
        "Spotted in your payments" to "आपके भुगतानों में दिखा", "Subscriptions & regular payments" to "सब्सक्रिप्शन और नियमित भुगतान",
        "Every month" to "हर महीने", "Nothing regular yet" to "अभी कुछ नियमित नहीं", "All bills" to "सभी बिल",
        // Settings
        "Data" to "डेटा", "Security" to "सुरक्षा", "Tracking" to "ट्रैकिंग", "Notifications" to "नोटिफिकेशन", "About" to "जानकारी",
        "Privacy" to "प्राइवेसी", "Privacy policy" to "प्राइवेसी पॉलिसी", "Version" to "वर्ज़न", "Language" to "भाषा",
        "App lock" to "ऐप लॉक", "Hide in recent apps" to "हाल के ऐप्स में छिपाएँ", "Hide income" to "आमदनी छिपाएँ",
        "Track cash as a wallet" to "कैश को वॉलेट की तरह ट्रैक करें", "Daily spending summary" to "रोज़ के खर्च का सारांश",
        "Summary time" to "सारांश का समय", "Notification settings" to "नोटिफिकेशन सेटिंग्स", "Scan SMS again" to "SMS फिर से पढ़ें",
        "Export data" to "डेटा एक्सपोर्ट", "Back up everything" to "सब कुछ बैकअप करें", "Restore backup" to "बैकअप वापस लाएँ",
        "Restore from backup" to "बैकअप से वापस लाएँ", "Delete all data" to "सारा डेटा मिटाएँ", "Skipped messages" to "छोड़े गए मैसेज",
        "Categories & detection" to "कैटेगरी और पहचान", "Find self transfers" to "अपने खातों के बीच ट्रांसफ़र खोजें",
        "Your name for self transfers" to "सेल्फ़ ट्रांसफ़र के लिए आपका नाम", "Sample data" to "सैंपल डेटा", "Remove sample data" to "सैंपल डेटा हटाएँ",
        "Off" to "बंद", "Turn on app lock" to "ऐप लॉक चालू करें",
        // Common buttons
        "Save" to "सेव करें", "Cancel" to "रद्द करें", "Delete" to "मिटाएँ", "Done" to "हो गया", "Close" to "बंद करें", "Add" to "जोड़ें",
        "Edit" to "बदलें", "Change" to "बदलें", "Undo" to "वापस करें", "Yes" to "हाँ", "Not now" to "अभी नहीं", "Later" to "बाद में",
        "Back" to "वापस", "Remove" to "हटाएँ", "Clear" to "साफ़ करें", "Show" to "दिखाएँ", "Open Settings" to "सेटिंग्स खोलें",
        "Ignore" to "छोड़ें", "It's my bank" to "यह मेरा बैंक है", "Unlock" to "अनलॉक करें", "+ Add" to "+ जोड़ें", "+ New" to "+ नया",
        "Agree & continue" to "सहमत हूँ, आगे बढ़ें", "Try with sample data first" to "पहले सैंपल डेटा से देखें",
        // Built-in categories
        "Food" to "खाना", "Groceries" to "किराना", "Shopping" to "शॉपिंग", "Travel" to "यात्रा", "Fuel" to "पेट्रोल",
        "Rent" to "किराया", "Entertainment" to "मनोरंजन", "Health" to "स्वास्थ्य", "Education" to "पढ़ाई", "EMI/Loan" to "EMI/लोन",
        "Investment" to "निवेश", "Transfers" to "ट्रांसफ़र", "ATM/Cash" to "ATM/कैश", "Insurance" to "बीमा", "Personal care" to "पर्सनल केयर",
        "Charges & fees" to "चार्ज और फ़ीस", "Gifts & donations" to "गिफ़्ट और दान", "Others" to "अन्य", "Salary" to "सैलरी",
        "Rent received" to "किराया मिला", "Dividend" to "डिविडेंड", "Interest" to "ब्याज", "Other income" to "अन्य आमदनी",
        "Self transfer" to "अपना ट्रांसफ़र",
    )
}

@Composable
fun tr(s: String): String {
    if (AppLang.code.value != "hi") return s
    Hindi.words[s]?.let { return it }
    if (s.startsWith("Spent in ")) return s.removePrefix("Spent in ") + " में खर्च"
    return s
}

/** Same as Material's Text, but fixed labels follow the chosen language. */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) = androidx.compose.material3.Text(
    text = tr(text), modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight,
    fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign,
    lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines,
    onTextLayout = onTextLayout, style = style,
)

@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) = androidx.compose.material3.Text(
    text = text, modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight,
    fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign,
    lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines,
    inlineContent = inlineContent, onTextLayout = onTextLayout, style = style,
)
