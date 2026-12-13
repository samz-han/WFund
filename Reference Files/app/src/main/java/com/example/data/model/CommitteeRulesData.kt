package com.example.data.model

data class RuleParagraph(
    val text: String,
    val isBullet: Boolean = false,
    val isNumbered: Boolean = false,
    val isHighlight: Boolean = false
)

data class RuleSection(
    val id: String,
    val number: Int?,
    val urduTitle: String,
    val englishTitle: String,
    val urduParagraphs: List<RuleParagraph>,
    val englishParagraphs: List<RuleParagraph>
)

object CommitteeRulesData {

    const val URDU_MAIN_TITLE = "امانہ سرکل (Amanah Circle)"
    const val URDU_SUBTITLE = "باہمی تعاون، مالی اعتماد اور بلا سود قرض کا نظام"

    const val ENGLISH_MAIN_TITLE = "Amanah Circle"
    const val ENGLISH_SUBTITLE = "Mutual Support, Financial Trust & Interest-Free Loan System"

    const val URDU_CLOSING_SLOGAN = "امانہ سرکل — آپس کا اعتماد، ایک دوسرے کا سہارا!"
    const val ENGLISH_CLOSING_SLOGAN = "Amanah Circle — Mutual Trust, Support for One Another!"

    val sections: List<RuleSection> = listOf(
        RuleSection(
            id = "intro",
            number = null,
            urduTitle = "امانہ سرکل کا تعارف اور مقصد",
            englishTitle = "Introduction & Purpose of Amanah Circle",
            urduParagraphs = listOf(
                RuleParagraph("امانہ سرکل ایک باہمی تعاون پر مبنی نظام ہے جس کا بنیادی مقصد ممبرز کو مالی مشکلات اور ہنگامی ضروریات کے وقت بلا سود قرض (Interest-Free Loan) فراہم کرنا ہے۔"),
                RuleParagraph("اس نظام میں تمام ممبرز ہر ماہ ایک طے شدہ رقم جمع کروائیں گے۔ ان تمام رقوم کو ایک مشترکہ فنڈ کی صورت میں جمع کیا جائے گا، جس میں سے ضرورت مند ممبرز کو کمیٹی کی منظوری سے بلا سود قرض فراہم کیا جائے گا۔"),
                RuleParagraph("ہمارا مقصد ایک ایسا بااعتماد نظام قائم کرنا ہے جہاں ہم سب ایک دوسرے کی مالی مشکلات میں مدد کر سکیں اور ضرورت کے وقت سود پر قرض لینے سے بچ سکیں۔")
            ),
            englishParagraphs = listOf(
                RuleParagraph("Amanah Circle is a mutual support system whose primary objective is to provide interest-free loans to members during financial difficulties and urgent needs."),
                RuleParagraph("In this system, all members deposit a fixed amount every month. These funds are pooled into a collective fund from which interest-free loans are provided to deserving members upon committee approval."),
                RuleParagraph("Our purpose is to build a trustworthy system where we can help each other in times of financial hardship and avoid borrowing on interest during emergencies.")
            )
        ),
        RuleSection(
            id = "rule_1",
            number = 1,
            urduTitle = "ممبرشپ اور شمولیت کے اصول",
            englishTitle = "Membership & Joining Rules",
            urduParagraphs = listOf(
                RuleParagraph("1. امانہ سرکل میں شمولیت باقاعدہ ممبرشپ فارم پُر کرنے اور اس پر دستخط کرنے کے بعد ہوگی۔", isNumbered = true),
                RuleParagraph("2. ہر نیا ممبر اس نظام کے تمام اصول و ضوابط کو سمجھنے اور قبول کرنے کا پابند ہوگا۔", isNumbered = true),
                RuleParagraph("3. اگر کوئی موجودہ ممبر اپنے ریفرنس سے کسی نئے شخص کو شامل کرواتا ہے تو اس شخص کی ذمہ داری ریفرنس دینے والے ممبر پر ہوگی۔", isNumbered = true),
                RuleParagraph("4. ریفرنس دینے والے ممبر کو اطمینان کرنا ہوگا کہ جس شخص کو وہ شامل کروا رہا ہے، وہ ہر ماہ اپنی طے شدہ کنٹریبیوشن ادا کرنے کی استطاعت رکھتا ہے۔", isNumbered = true),
                RuleParagraph("5. ہر ممبر اپنی ماہانہ ادائیگی اور قرض کی واپسی کی ذمہ داری خود پوری کرے گا۔", isNumbered = true)
            ),
            englishParagraphs = listOf(
                RuleParagraph("1. Joining Amanah Circle takes effect after completing and signing the official Membership Registration Form.", isNumbered = true),
                RuleParagraph("2. Every new member is bound to understand and accept all rules and regulations of this system.", isNumbered = true),
                RuleParagraph("3. If an existing member introduces a new person through their reference, reasonable responsibility for verifying that member rests with the referring member.", isNumbered = true),
                RuleParagraph("4. The referring member must ensure that the applicant they introduce has the ability to pay their fixed monthly contribution every month.", isNumbered = true),
                RuleParagraph("5. Every member is personally responsible for fulfilling their monthly contributions and loan repayments.", isNumbered = true)
            )
        ),
        RuleSection(
            id = "rule_2",
            number = 2,
            urduTitle = "ماہانہ کنٹریبیوشن (Monthly Contribution)",
            englishTitle = "Monthly Contribution",
            urduParagraphs = listOf(
                RuleParagraph("1. ہر ممبر ہر ماہ اپنی طے شدہ رقم مشترکہ فنڈ میں جمع کروائے گا۔", isNumbered = true),
                RuleParagraph("2. ہر مہینے کی 5 تاریخ ادائیگی کی آخری تاریخ (Last Date) ہوگی۔", isNumbered = true),
                RuleParagraph("3. تمام ممبرز کے لیے ضروری ہے کہ وہ ہر ماہ 5 تاریخ تک اپنی ادائیگی مکمل کریں۔", isNumbered = true),
                RuleParagraph("4. وقت پر ادائیگی کرنا ہر ممبر کی بنیادی ذمہ داری ہوگی تاکہ مشترکہ فنڈ کا نظام باقاعدگی سے چلتا رہے۔", isNumbered = true)
            ),
            englishParagraphs = listOf(
                RuleParagraph("1. Every member shall deposit their fixed monthly amount into the collective fund each month.", isNumbered = true),
                RuleParagraph("2. The 5th of every month is the final due date (Last Date) for payment.", isNumbered = true),
                RuleParagraph("3. All members must complete their monthly payment on or before the 5th of every month.", isNumbered = true),
                RuleParagraph("4. Paying on time is a core responsibility of every member so the collective fund runs smoothly and consistently.", isNumbered = true)
            )
        ),
        RuleSection(
            id = "rule_3",
            number = 3,
            urduTitle = "بلا سود قرض (Interest-Free Loan)",
            englishTitle = "Interest-Free Loan",
            urduParagraphs = listOf(
                RuleParagraph("امانہ سرکل کا بنیادی مقصد ممبرز کو ضرورت کے وقت بلا سود قرض فراہم کرنا ہے۔"),
                RuleParagraph("1. صرف رجسٹرڈ ممبرز قرض کے لیے درخواست دے سکتے ہیں۔", isNumbered = true),
                RuleParagraph("2. قرض حاصل کرنے کے لیے ممبر کو کمیٹی کے کسی بھی ایک ممبر کو تحریری درخواست دینا ہوگی۔", isNumbered = true),
                RuleParagraph("3. درخواست سافٹ کاپی (WhatsApp یا ڈیجیٹل) یا ہارڈ کاپی کی صورت میں دی جا سکتی ہے۔", isNumbered = true),
                RuleParagraph("4. درخواست میں قرض کی مطلوبہ رقم، ضرورت کی وجہ اور رقم کے استعمال کا مقصد واضح کرنا ضروری ہوگا۔", isNumbered = true),
                RuleParagraph("5. قرض دینے یا نہ دینے کا فیصلہ تین رکنی کمیٹی کرے گی۔", isNumbered = true),
                RuleParagraph("6. قرض کی منظوری مشترکہ فنڈ میں دستیاب رقم اور ممبر کی ضرورت کو مدنظر رکھتے ہوئے دی جائے گی۔", isNumbered = true),
                RuleParagraph("7. ترجیح حقیقی ضروریات، مثلاً ایمرجنسی، علاج، گھریلو مسائل اور دیگر اہم مالی ضروریات کو دی جائے گی۔", isNumbered = true),
                RuleParagraph("8. کسی بھی ممبر کو قرض دینا اس کا خودکار حق نہیں ہوگا بلکہ یہ دستیاب فنڈ اور کمیٹی کی منظوری سے مشروط ہوگا۔", isNumbered = true)
            ),
            englishParagraphs = listOf(
                RuleParagraph("The primary objective of Amanah Circle is to provide interest-free loans to members in times of need."),
                RuleParagraph("1. Only registered members may apply for a loan.", isNumbered = true),
                RuleParagraph("2. To request a loan, a member must submit a written application to any committee member.", isNumbered = true),
                RuleParagraph("3. Applications may be submitted as a soft copy (WhatsApp or digital) or hard copy.", isNumbered = true),
                RuleParagraph("4. The application must clearly state the requested amount, the reason for need, and the intended purpose of the loan.", isNumbered = true),
                RuleParagraph("5. Approval or refusal of a loan is decided by the three-member committee.", isNumbered = true),
                RuleParagraph("6. Loan approval depends on the funds available in the collective pool and the member's need.", isNumbered = true),
                RuleParagraph("7. Priority is given to genuine needs such as emergencies, medical treatment, urgent household difficulties, and other essential financial needs.", isNumbered = true),
                RuleParagraph("8. Receiving a loan is not an automatic entitlement; it is subject to available funds and committee approval.", isNumbered = true)
            )
        ),
        RuleSection(
            id = "rule_4",
            number = 4,
            urduTitle = "قرض کی واپسی اور ماہانہ اقساط (Installments)",
            englishTitle = "Loan Repayment & Monthly Installments",
            urduParagraphs = listOf(
                RuleParagraph("1. ہر قرض کی واپسی کا دورانیہ اور ماہانہ قسط کمیٹی طے کرے گی۔", isNumbered = true),
                RuleParagraph("2. قرض مکمل طور پر بلا سود ہوگا۔ کسی قسم کا سود یا اضافی منافع وصول نہیں کیا جائے گا۔", isNumbered = true),
                RuleParagraph("3. قرض لینے والا ممبر اپنی ماہانہ کنٹریبیوشن کے ساتھ قرض کی مقررہ قسط بھی ادا کرنے کا پابند ہوگا۔", isNumbered = true),
                RuleParagraph(
                    "مثال: اگر کسی ممبر کو 100,000 روپے قرض دیا جاتا ہے اور کمیٹی اس کی واپسی کے لیے 20 ماہ مقرر کرتی ہے تو:\n" +
                    "• کل قرض: 100,000 روپے\n" +
                    "• واپسی کا دورانیہ: 20 ماہ\n" +
                    "• ماہانہ قرض کی قسط: 5,000 روپے\n" +
                    "• اس کے علاوہ معمول کی ماہانہ کنٹریبیوشن بھی ادا کرنا ہوگی۔",
                    isHighlight = true
                ),
                RuleParagraph("اس طرح ممبر ہر ماہ اپنی کنٹریبیوشن اور قرض کی قسط دونوں ادا کرے گا، جب تک قرض مکمل طور پر واپس نہ ہو جائے۔")
            ),
            englishParagraphs = listOf(
                RuleParagraph("1. The repayment period and monthly installment amount for each loan shall be determined by the committee.", isNumbered = true),
                RuleParagraph("2. The loan is completely interest-free. No interest or extra profit of any kind shall be charged.", isNumbered = true),
                RuleParagraph("3. A borrowing member is obligated to pay the fixed monthly loan installment along with their regular monthly contribution on or before the 5th of every month.", isNumbered = true),
                RuleParagraph(
                    "Example: If a member is granted a loan of PKR 100,000 with a 20-month repayment period:\n" +
                    "• Total Loan: PKR 100,000\n" +
                    "• Repayment Period: 20 Months\n" +
                    "• Monthly Loan Installment: PKR 5,000\n" +
                    "• Regular monthly contribution must also be paid alongside the installment.",
                    isHighlight = true
                ),
                RuleParagraph("Thus, the member pays both their monthly contribution and loan installment each month until the loan is fully repaid.")
            )
        ),
        RuleSection(
            id = "rule_5",
            number = 5,
            urduTitle = "ادائیگی کا طریقہ (Payment Methods)",
            englishTitle = "Payment Methods",
            urduParagraphs = listOf(
                RuleParagraph("ممبرز اپنی ماہانہ کنٹریبیوشن اور قرض کی اقساط درج ذیل طریقوں سے ادا کر سکتے ہیں:"),
                RuleParagraph("• نقد ادائیگی (Cash): ممبر کمیٹی کے کسی بھی ایک ممبر کو براہِ راست نقد رقم دے سکتا ہے۔", isBullet = true),
                RuleParagraph("• ڈیجیٹل ادائیگی (Online Transfer): بینک ٹرانسفر، EasyPaisa یا JazzCash کے ذریعے بھی رقم جمع کروائی جا سکتی ہے۔", isBullet = true),
                RuleParagraph("اہم ہدایت: آن لائن ادائیگی کرنے والا ہر ممبر اپنی ٹرانزیکشن کی رسید (Screenshot/Receipt) لازمی طور پر WhatsApp گروپ میں شیئر کرے گا تاکہ ادائیگی کا باقاعدہ ریکارڈ موجود رہے۔", isHighlight = true)
            ),
            englishParagraphs = listOf(
                RuleParagraph("Members may pay their monthly contributions and loan installments using the following methods:"),
                RuleParagraph("• Cash Payment: A member may hand over cash directly to any committee member.", isBullet = true),
                RuleParagraph("• Digital Payment (Online Transfer): Payments may also be sent via Bank Transfer, EasyPaisa, or JazzCash.", isBullet = true),
                RuleParagraph("Important Notice: Every member paying online must share their transaction receipt or screenshot in the WhatsApp group so an accurate payment record is maintained.", isHighlight = true)
            )
        ),
        RuleSection(
            id = "rule_6",
            number = 6,
            urduTitle = "کمیٹی ممبرز اور ان کی ذمہ داریاں",
            englishTitle = "Committee Members & Responsibilities",
            urduParagraphs = listOf(
                RuleParagraph("امانہ سرکل کے انتظام اور نگرانی کے لیے تین کمیٹی ممبرز ہوں گے۔"),
                RuleParagraph("کمیٹی کی بنیادی ذمہ داریاں:"),
                RuleParagraph("• ممبرز کی شمولیت اور ریکارڈ کی نگرانی۔", isBullet = true),
                RuleParagraph("• ماہانہ کنٹریبیوشن اور وصولیوں کا حساب رکھنا۔", isBullet = true),
                RuleParagraph("• قرض کی درخواستوں کا جائزہ لینا۔", isBullet = true),
                RuleParagraph("• قرض کی منظوری، رقم اور واپسی کی مدت کا فیصلہ کرنا۔", isBullet = true),
                RuleParagraph("• قرض کی اقساط اور دیگر مالی معاملات کا ریکارڈ برقرار رکھنا۔", isBullet = true),
                RuleParagraph("• ممبرز کے درمیان مالی معاملات کو شفاف رکھنا۔", isBullet = true),
                RuleParagraph("• ضرورت پڑنے پر کسی ممبر کی ممبرشپ ختم کرنے کا فیصلہ کرنا۔", isBullet = true)
            ),
            englishParagraphs = listOf(
                RuleParagraph("There shall be three committee members to manage and supervise Amanah Circle."),
                RuleParagraph("Core Responsibilities of the Committee:"),
                RuleParagraph("• Overseeing member enrollment and official records.", isBullet = true),
                RuleParagraph("• Maintaining accounts of monthly contributions and collections.", isBullet = true),
                RuleParagraph("• Reviewing loan applications fairly.", isBullet = true),
                RuleParagraph("• Deciding loan approval, approved amount, and repayment period.", isBullet = true),
                RuleParagraph("• Keeping complete records of loan installments and financial transactions.", isBullet = true),
                RuleParagraph("• Maintaining transparency in all financial matters among members.", isBullet = true),
                RuleParagraph("• Deciding on membership termination when necessary.", isBullet = true)
            )
        ),
        RuleSection(
            id = "rule_7",
            number = 7,
            urduTitle = "ممبرشپ ختم کرنا یا فنڈ واپس لینا (Withdrawal)",
            englishTitle = "Membership Withdrawal & Fund Refund",
            urduParagraphs = listOf(
                RuleParagraph("ہر ممبر کو یہ سہولت حاصل ہوگی کہ وہ اپنی مرضی سے کسی بھی وقت امانہ سرکل سے نکلنے کی درخواست دے سکتا ہے۔ اس کے لیے درج ذیل اصول ہوں گے:"),
                RuleParagraph("1. ممبر اپنی ممبرشپ ختم کرنے کے لیے کمیٹی کو اطلاع دے گا۔", isNumbered = true),
                RuleParagraph("2. اس ممبر کا مکمل مالی حساب کتاب کیا جائے گا۔", isNumbered = true),
                RuleParagraph("3. اس کے جمع شدہ فنڈ، واجب الادا قرض اور دیگر مالی معاملات کا حساب واضح کیا جائے گا۔", isNumbered = true),
                RuleParagraph("4. اگر ممبر نے کوئی قرض لیا ہوا ہے تو اس کی باقی ماندہ رقم بھی حساب میں شامل ہوگی۔", isNumbered = true),
                RuleParagraph("5. تمام واجبات اور بقایا جات ایڈجسٹ کرنے کے بعد اس کی قابلِ واپسی رقم طے کی جائے گی۔", isNumbered = true),
                RuleParagraph("6. رقم کی واپسی ماہانہ کلیکشن مکمل ہونے کے بعد، یعنی 5 تاریخ کو کی جائے گی، بشرطیکہ متعلقہ رقم فنڈ میں دستیاب ہو۔", isNumbered = true),
                RuleParagraph("اہم وضاحت: چونکہ مشترکہ فنڈ کی کچھ رقم دوسرے ممبرز کو قرض کی صورت میں دی گئی ہو سکتی ہے، اس لیے کسی ممبر کے نکلنے پر اس کی پوری رقم فوری واپس کرنا ممکن نہیں ہوگا۔ ایسی صورت میں اس کی رقم قرضوں کی واپسی اور فنڈ میں رقم دستیاب ہونے کے مطابق واپس کی جائے گی۔ کمیٹی ممبر کو متوقع واپسی کا شیڈول فراہم کرے گی۔", isHighlight = true),
                RuleParagraph("7. رقم کی واپسی اور حساب کلیئر ہونے کے بعد ممبرشپ ختم ہو جائے گی۔", isNumbered = true),
                RuleParagraph("8. ایک مرتبہ ممبرشپ ختم کرنے کے بعد دوبارہ شمولیت خودکار طور پر نہیں ہوگی۔ دوبارہ شامل کرنے یا نہ کرنے کا فیصلہ کمیٹی کرے گی۔", isNumbered = true)
            ),
            englishParagraphs = listOf(
                RuleParagraph("Every member has the option to request withdrawal from Amanah Circle at any time under the following rules:"),
                RuleParagraph("1. The member shall formally notify the committee of their intent to end membership.", isNumbered = true),
                RuleParagraph("2. A full financial settlement calculation will be prepared for that member.", isNumbered = true),
                RuleParagraph("3. Deposited contributions, outstanding loans, and any other financial balances will be clearly accounted for.", isNumbered = true),
                RuleParagraph("4. If the member has an active loan, the remaining balance will be included in the settlement.", isNumbered = true),
                RuleParagraph("5. After adjusting all obligations and dues, the refundable net amount will be finalized.", isNumbered = true),
                RuleParagraph("6. Refund payout will take place after monthly collections are completed—on the 5th of the month—provided funds are available.", isNumbered = true),
                RuleParagraph("Important Explanation: Since a portion of the collective fund may currently be lent out to other members, immediate lump-sum payout may not always be possible. Refunds will be disbursed according to loan recoveries and fund availability, and the committee will provide an expected payout schedule.", isHighlight = true),
                RuleParagraph("7. Membership formally concludes once accounts are settled and the refund is completed.", isNumbered = true),
                RuleParagraph("8. Re-joining after withdrawal is not automatic; readmission is subject to committee approval.", isNumbered = true)
            )
        ),
        RuleSection(
            id = "rule_8",
            number = 8,
            urduTitle = "قرض لینے کے بعد ممبرشپ ختم کرنے کے اصول",
            englishTitle = "Ending Membership With an Active Loan",
            urduParagraphs = listOf(
                RuleParagraph("اگر کوئی ممبر قرض حاصل کرنے کے بعد امانہ سرکل سے نکلنا چاہتا ہے تو:"),
                RuleParagraph("1. ممبرشپ ختم کرنے سے اس کے قرض کی واپسی کی ذمہ داری ختم نہیں ہوگی۔", isNumbered = true),
                RuleParagraph("2. ممبر کے ذمے باقی تمام قرض کا حساب کیا جائے گا۔", isNumbered = true),
                RuleParagraph("3. ممبر کو باقی قرض کی رقم طے شدہ اقساط کے مطابق یا کمیٹی کے ساتھ تحریری طور پر طے شدہ طریقے کے مطابق واپس کرنا ہوگی۔", isNumbered = true),
                RuleParagraph("4. ممبر کے جمع شدہ فنڈ اور باقی قرض کا حساب کیا جائے گا اور دونوں کو باقاعدہ ریکارڈ میں ایڈجسٹ کیا جائے گا۔", isNumbered = true),
                RuleParagraph("5. اگر قرض کی رقم اس کے جمع شدہ فنڈ سے زیادہ ہو تو باقی قرض کی ادائیگی ممبر کی ذمہ داری ہوگی۔", isNumbered = true),
                RuleParagraph("6. قرض کی مکمل واپسی تک ممبر کی مالی ذمہ داری برقرار رہے گی، چاہے اس کی ممبرشپ ختم ہو چکی ہو۔", isNumbered = true)
            ),
            englishParagraphs = listOf(
                RuleParagraph("If a member wishes to exit Amanah Circle after taking a loan:"),
                RuleParagraph("1. Terminating membership does not cancel or waive the obligation to repay the loan.", isNumbered = true),
                RuleParagraph("2. All remaining loan balance owed by the member will be calculated.", isNumbered = true),
                RuleParagraph("3. The member must repay the remaining balance according to the agreed installment schedule or a written plan approved by the committee.", isNumbered = true),
                RuleParagraph("4. Accumulated contributions and outstanding loan balance will be calculated and properly adjusted in the official ledger.", isNumbered = true),
                RuleParagraph("5. If the loan balance exceeds the member's accumulated contributions, paying the remaining balance remains the member's obligation.", isNumbered = true),
                RuleParagraph("6. Financial liability continues until the loan is completely repaid, even after membership ends.", isNumbered = true)
            )
        ),
        RuleSection(
            id = "rule_9",
            number = 9,
            urduTitle = "ایک سے زیادہ ممبرز کی قرض کی درخواستوں کی صورت میں ترجیح",
            englishTitle = "Priority for Multiple Loan Requests",
            urduParagraphs = listOf(
                RuleParagraph("اگر ایک ہی وقت میں کئی ممبرز قرض کے لیے درخواست دیتے ہیں اور فنڈ میں تمام درخواستیں پوری کرنے کے لیے رقم دستیاب نہیں ہوتی تو:"),
                RuleParagraph("1. سب سے پہلے حقیقی ایمرجنسی اور فوری ضرورت کو ترجیح دی جائے گی۔", isNumbered = true),
                RuleParagraph("2. علاج، حادثات اور دیگر ناگزیر ضروریات کو ترجیح دی جا سکتی ہے۔", isNumbered = true),
                RuleParagraph("3. کمیٹی ممبر کی مالی صورتحال، ضرورت کی نوعیت اور قرض واپس کرنے کی صلاحیت کو مدنظر رکھے گی۔", isNumbered = true),
                RuleParagraph("4. اگر دو یا زیادہ درخواستیں یکساں اہمیت کی ہوں تو کمیٹی باہمی مشاورت سے فیصلہ کرے گی۔", isNumbered = true),
                RuleParagraph("5. کسی بھی ممبر کو صرف درخواست دینے کی بنیاد پر قرض کی ضمانت حاصل نہیں ہوگی۔", isNumbered = true)
            ),
            englishParagraphs = listOf(
                RuleParagraph("If multiple members apply for loans simultaneously and available funds cannot cover all requests:"),
                RuleParagraph("1. Genuine emergencies and urgent needs receive highest priority.", isNumbered = true),
                RuleParagraph("2. Medical treatment, accidents, and unavoidable urgent necessities may be prioritized.", isNumbered = true),
                RuleParagraph("3. The committee considers each member's financial situation, urgency, and repayment capacity.", isNumbered = true),
                RuleParagraph("4. If two or more applications carry equal urgency, the committee decides through mutual consultation.", isNumbered = true),
                RuleParagraph("5. Submitting an application alone does not guarantee loan approval.", isNumbered = true)
            )
        ),
        RuleSection(
            id = "rule_10",
            number = 10,
            urduTitle = "فنڈ کی حفاظت اور رقم کی واپسی کا طریقہ",
            englishTitle = "Fund Protection & Refund Process",
            urduParagraphs = listOf(
                RuleParagraph("امانہ سرکل کا فنڈ ممبرز کی مشترکہ امانت ہے۔"),
                RuleParagraph("1. تمام جمع شدہ رقوم اور جاری کردہ قرضوں کا باقاعدہ ریکارڈ رکھا جائے گا۔", isNumbered = true),
                RuleParagraph("2. کسی ممبر کے نکلنے پر پہلے اس کے مالی معاملات اور واجبات کا حساب مکمل کیا جائے گا۔", isNumbered = true),
                RuleParagraph("3. اگر فنڈ کی کچھ رقم دوسرے ممبرز کو قرض دی گئی ہو تو اس رقم کی واپسی تک متعلقہ ممبر کے فنڈ کی فوری واپسی ممکن نہیں ہوگی۔", isNumbered = true),
                RuleParagraph("4. ایسے ممبر کو اس کے بقایا فنڈ کی واپسی کے لیے ایک واضح شیڈول دیا جائے گا۔", isNumbered = true),
                RuleParagraph("5. قرضوں کی وصولی کے بعد دستیاب رقم سے ممبر کی قابلِ واپسی رقم ادا کی جائے گی۔", isNumbered = true),
                RuleParagraph("6. کمیٹی تمام ممبرز کے فنڈ اور قرضوں کے ریکارڈ کو شفاف اور قابلِ جانچ رکھے گی۔", isNumbered = true)
            ),
            englishParagraphs = listOf(
                RuleParagraph("The Amanah Circle fund is a shared trust (Amanah) belonging to all members."),
                RuleParagraph("1. Accurate records are maintained for all collected funds and disbursed loans.", isNumbered = true),
                RuleParagraph("2. Upon a member's withdrawal, their full financial account and obligations are reconciled first.", isNumbered = true),
                RuleParagraph("3. If portions of the fund are currently lent to other members, immediate full payout is not possible until recoveries occur.", isNumbered = true),
                RuleParagraph("4. Such members will receive a clear disbursement schedule for their remaining refundable balance.", isNumbered = true),
                RuleParagraph("5. Refundable amounts are paid from funds becoming available after loan recoveries.", isNumbered = true),
                RuleParagraph("6. The committee keeps all member contribution and loan records transparent and auditable.", isNumbered = true)
            )
        ),
        RuleSection(
            id = "rule_11",
            number = 11,
            urduTitle = "عدم ادائیگی، خلاف ورزی اور قانونی کارروائی",
            englishTitle = "Non-Payment, Violations & Legal Action",
            urduParagraphs = listOf(
                RuleParagraph("امانہ سرکل اعتماد، امانت داری اور مالی ذمہ داری پر قائم ہے۔ ہر ممبر دستخط شدہ ممبرشپ فارم اور طے شدہ شرائط کے مطابق اپنی ادائیگیوں کا پابند ہوگا۔"),
                RuleParagraph("اگر کوئی ممبر:"),
                RuleParagraph("• مقررہ تاریخ پر ماہانہ کنٹریبیوشن ادا نہیں کرتا۔", isBullet = true),
                RuleParagraph("• قرض کی ماہانہ اقساط وقت پر ادا نہیں کرتا۔", isBullet = true),
                RuleParagraph("• قرض لینے کے بعد جان بوجھ کر ادائیگی سے گریز کرتا ہے۔", isBullet = true),
                RuleParagraph("• بار بار وعدہ خلافی کرتا ہے۔", isBullet = true),
                RuleParagraph("• یا کسی بھی طریقے سے مشترکہ فنڈ اور دیگر ممبرز کے مالی حقوق کو نقصان پہنچاتا ہے۔", isBullet = true),
                RuleParagraph("تو کمیٹی درج ذیل اقدامات کر سکتی ہے:"),
                RuleParagraph("1. ممبر کو ادائیگی کے لیے باقاعدہ یاد دہانی اور نوٹس دیا جائے گا۔", isNumbered = true),
                RuleParagraph("2. ممبر سے عدم ادائیگی کی وجہ دریافت کی جائے گی۔", isNumbered = true),
                RuleParagraph("3. مناسب مہلت اور موقع دینے کے باوجود ادائیگی نہ کرنے کی صورت میں کمیٹی اس کی ممبرشپ ختم کرنے کا فیصلہ کر سکتی ہے۔", isNumbered = true),
                RuleParagraph("4. ممبر کے ذمے موجود تمام واجبات اور بقایا قرض کا باقاعدہ حساب کیا جائے گا۔", isNumbered = true),
                RuleParagraph("5. اگر کوئی ممبر جان بوجھ کر قرض واپس نہیں کرتا یا اپنی مالی ذمہ داری پوری کرنے سے انکار کرتا ہے تو امانہ سرکل کو اس کے خلاف قانون کے مطابق باقاعدہ قانونی کارروائی کرنے کا حق حاصل ہوگا۔", isNumbered = true),
                RuleParagraph("6. ضرورت پڑنے پر متعلقہ عدالت یا مجاز قانونی فورم سے قرض کی رقم اور دیگر واجبات کی وصولی کے لیے رجوع کیا جا سکتا ہے۔", isNumbered = true),
                RuleParagraph("7. قانونی کارروائی کے لیے ممبرشپ فارم، دستخط شدہ معاہدہ، ادائیگیوں کا ریکارڈ، قرض کی درخواست، قرض کی منظوری اور رقم کی منتقلی کے ثبوت استعمال کیے جا سکتے ہیں۔", isNumbered = true),
                RuleParagraph("اہم بات: ممبرشپ ختم ہونے یا ممبر کے سسٹم سے نکلنے سے اس کے ذمے موجود قرض یا دیگر قانونی مالی ذمہ داریاں ختم نہیں ہوں گی۔", isHighlight = true)
            ),
            englishParagraphs = listOf(
                RuleParagraph("Amanah Circle rests on trust, honesty, and financial accountability. Every member is bound by their signed registration form and agreed terms."),
                RuleParagraph("If any member:"),
                RuleParagraph("• Fails to pay their monthly contribution by the due date (5th of every month).", isBullet = true),
                RuleParagraph("• Fails to pay monthly loan installments on time.", isBullet = true),
                RuleParagraph("• Deliberately avoids repayment after receiving a loan.", isBullet = true),
                RuleParagraph("• Repeatedly breaks payment commitments.", isBullet = true),
                RuleParagraph("• Harms the collective fund or financial rights of other members in any way.", isBullet = true),
                RuleParagraph("Then the committee may take the following actions:"),
                RuleParagraph("1. Issue formal reminders and payment notices to the member.", isNumbered = true),
                RuleParagraph("2. Inquire into the reason for non-payment.", isNumbered = true),
                RuleParagraph("3. Terminate membership if payment is still not made despite reasonable notice and opportunity.", isNumbered = true),
                RuleParagraph("4. Calculate all outstanding dues and remaining loan balances owed by the member.", isNumbered = true),
                RuleParagraph("5. Initiate formal legal proceedings under applicable law if the member deliberately defaults or refuses repayment.", isNumbered = true),
                RuleParagraph("6. Approach a competent court or legal forum to recover outstanding loan amounts and dues if necessary.", isNumbered = true),
                RuleParagraph("7. Present the signed Membership Form, Loan Agreement, payment ledger, loan application, committee approval, and transfer proofs as evidence in legal proceedings.", isNumbered = true),
                RuleParagraph("Important Note: Termination or exit from membership never cancels outstanding loan balances or legal financial obligations.", isHighlight = true)
            )
        ),
        RuleSection(
            id = "rule_12",
            number = 12,
            urduTitle = "امانہ سرکل کے بنیادی اصول",
            englishTitle = "Core Principles of Amanah Circle",
            urduParagraphs = listOf(
                RuleParagraph("امانہ سرکل درج ذیل بنیادی اصولوں پر قائم ہے:"),
                RuleParagraph("• امانت داری: ہر ممبر کے پیسے امانت ہیں۔", isBullet = true),
                RuleParagraph("• شفافیت: تمام مالی معاملات کا باقاعدہ ریکارڈ رکھا جائے گا۔", isBullet = true),
                RuleParagraph("• باہمی تعاون: ممبرز ایک دوسرے کی مالی مشکلات میں مدد کریں گے۔", isBullet = true),
                RuleParagraph("• بلا سود قرض: کسی بھی قرض پر سود یا اضافی منافع نہیں لیا جائے گا۔", isBullet = true),
                RuleParagraph("• وقت کی پابندی: ہر ممبر مقررہ تاریخ تک اپنی ادائیگی مکمل کرے گا۔", isBullet = true),
                RuleParagraph("• ذمہ داری: ہر ممبر اپنے مالی وعدوں کو پورا کرے گا۔", isBullet = true),
                RuleParagraph("• اجتماعی مفاد: تمام فیصلے امانہ سرکل کے اجتماعی مفاد کو مدنظر رکھ کر کیے جائیں گے۔", isBullet = true)
            ),
            englishParagraphs = listOf(
                RuleParagraph("Amanah Circle is built upon the following foundational principles:"),
                RuleParagraph("• Trustworthiness (Amanah): Every member's money is held in sacred trust.", isBullet = true),
                RuleParagraph("• Transparency: Proper records are maintained for all financial transactions.", isBullet = true),
                RuleParagraph("• Mutual Support: Members support one another through financial hardships.", isBullet = true),
                RuleParagraph("• Interest-Free Loans: Zero interest or profit is ever charged on any loan.", isBullet = true),
                RuleParagraph("• Punctuality: Every member completes payments on or before the 5th of each month.", isBullet = true),
                RuleParagraph("• Accountability: Every member honors their financial commitments.", isBullet = true),
                RuleParagraph("• Collective Welfare: All decisions are made keeping the collective welfare of Amanah Circle in mind.", isBullet = true)
            )
        ),
        RuleSection(
            id = "closing",
            number = null,
            urduTitle = "ہمارا مقصد اور آپ کی شرکت",
            englishTitle = "Our Purpose & Your Participation",
            urduParagraphs = listOf(
                RuleParagraph("امانہ سرکل صرف پیسے جمع کرنے کا نام نہیں بلکہ ایک دوسرے کے لیے آسانی پیدا کرنے، مشکل وقت میں سہارا بننے اور باہمی اعتماد کا نظام قائم کرنے کی ایک کوشش ہے۔"),
                RuleParagraph("ہم چاہتے ہیں کہ ہر ممبر کا ماہانہ تعاون ایک مشترکہ فنڈ بنے، جو کسی بھی ممبر کی حقیقی ضرورت کے وقت اس کے کام آ سکے۔"),
                RuleParagraph("اس نظام میں آپ کی جمع شدہ رقم کا باقاعدہ ریکارڈ رکھا جائے گا۔ آپ کو ممبرشپ ختم کرکے اپنا حساب کلیئر کروانے اور قابلِ واپسی رقم حاصل کرنے کا حق حاصل ہوگا، البتہ واپسی فنڈ کی دستیابی اور پہلے سے جاری کردہ قرضوں کی وصولی سے مشروط ہوگی۔"),
                RuleParagraph("آئیے! ایک دوسرے کا سہارا بنیں، سود سے بچیں اور باہمی تعاون کے ذریعے ایک مضبوط مالی نظام قائم کریں۔", isHighlight = true)
            ),
            englishParagraphs = listOf(
                RuleParagraph("Amanah Circle is not merely about pooling money—it is an effort to ease burdens for one another, stand together in difficult times, and establish a system of mutual trust."),
                RuleParagraph("We strive for every member's monthly contribution to grow a shared fund ready to serve any member in genuine need."),
                RuleParagraph("Your deposited funds are accurately recorded in this system. You retain the right to end your membership, settle your account, and receive your refundable balance subject to fund availability and recovery of previously disbursed loans."),
                RuleParagraph("Let us support one another, stay free of interest, and build a strong financial circle through mutual cooperation.", isHighlight = true)
            )
        )
    )

    fun buildShareableRulesText(isUrdu: Boolean): String {
        val sb = StringBuilder()
        if (isUrdu) {
            sb.appendLine(URDU_MAIN_TITLE)
            sb.appendLine(URDU_SUBTITLE)
            sb.appendLine("=".repeat(36))
            sections.forEach { section ->
                sb.appendLine()
                val heading = if (section.number != null) "${section.number}. ${section.urduTitle}" else section.urduTitle
                sb.appendLine(heading)
                section.urduParagraphs.forEach { p ->
                    sb.appendLine(p.text)
                }
            }
            sb.appendLine()
            sb.append(URDU_CLOSING_SLOGAN)
        } else {
            sb.appendLine(ENGLISH_MAIN_TITLE)
            sb.appendLine(ENGLISH_SUBTITLE)
            sb.appendLine("=".repeat(36))
            sections.forEach { section ->
                sb.appendLine()
                val heading = if (section.number != null) "${section.number}. ${section.englishTitle}" else section.englishTitle
                sb.appendLine(heading)
                section.englishParagraphs.forEach { p ->
                    sb.appendLine(p.text)
                }
            }
            sb.appendLine()
            sb.append(ENGLISH_CLOSING_SLOGAN)
        }
        return sb.toString()
    }
}
