# Bank loans and credit cards: design plan

Status: **L1 built in v0.9.0** (bank / finance loans). L2–L4 not started. Differences from the
draft below: interest and fees share one category (`categoryId`, no separate fee category), and
rate changes are edited in the loan form (the loan screen's "Change rate" opens it).

Goal: track money borrowed from a bank or finance company (home, car, consumer and cash loans) and
credit cards, including the interest. The app shows what is owed, what the next payment is and how
much interest has been paid so far and is still to come, and records the payments without counting
interest twice or counting principal as spending.

## 1. What the research found

Sources are listed at the end. Bank blogs and legal summary sites are secondary sources: check a
real contract or statement before relying on any number below.

### 1.1 Installment loans (vay trả góp: home, car, consumer, cash)

| Topic | Finding |
|---|---|
| **Equal principal, decreasing interest** (dư nợ giảm dần, gốc đều) | Interest each period = remaining principal × rate. The principal part is the same every period, so the total payment falls over time. Example from the sources: 100M VND at 12%/year over 12 months → 6.5M total interest. |
| **Flat rate** (lãi phẳng, on the original amount) | Interest is charged on the original amount every month, however much is already repaid. Same example → 12M total interest. Consumer finance companies quote rates this way. |
| **Annuity / equal installments** | Fixed payment `PMT = P·i / (1 − (1+i)^−n)`, with `i` = annual rate ÷ 12. Each period: interest = balance × i, principal = PMT − interest. The interest part shrinks and the principal part grows. Textbook example: 500,000 at 14% over 24 months → 24,006.44 per month. |
| **Interest only, principal at the end** | Monthly interest, with the principal repaid at the end of the term. [Inference] Common for short loans and overdrafts; my searches did not cover this case. |
| **Day count** | Circular 14/2017/TT-NHNN: a year of interest is **365 days** (not 360) from 1-1-2018. Interest = balance × days actually held × annual rate / 365. [Unverified: secondary sources] |
| **Promotional, then floating rate** (home loans) | A fixed rate for the first 6–36 months, then the **bank's base rate + a margin** (around 3–4%/year, up to 3–7%). The later rate is not known in advance. [Unverified: figures vary by source and date] |
| **Prepayment** | Prepayment fees exist, but the results gave no standard level: it is in the contract. Borrowers often prepay or move to another bank when the promotional rate ends. |
| **Overdue** | Circular 39/2016: interest on overdue principal ≤ **150%** of the loan rate; late-interest charge ≤ **10%/year** on the unpaid interest. Amended by 52/2025/TT-NHNN; I could not confirm the current caps. [Unverified] |

### 1.2 Credit cards (thẻ tín dụng)

| Topic | Finding [Unverified: bank blogs and fee tables; they differ by bank] |
|---|---|
| Interest-free period | Usually **45–55 days**: the statement cycle (~30 days) plus about 15 days to the due date. A purchase made close to the statement day gets fewer interest-free days. |
| Paying only part of the bill | When the statement is not paid in full, interest runs **from the transaction date** on the unpaid part. |
| Cash withdrawal | No interest-free period: interest from the day of withdrawal, plus a fee of about **2–4%**. |
| Minimum payment | About 5% of the statement balance, or for example 7% or at least 100,000 VND (Home Credit), plus installments due. |
| Installment conversion (trả góp qua thẻ) | "0%" installments often still carry a **monthly conversion fee** (e.g. 1.5%/month, Home Credit). The installment due each month is part of the minimum payment. |
| Late payment | A fee that grows with repeated late payments (e.g. 0.12%/day at Home Credit). |

### 1.3 How other finance apps do it

| App | Model |
|---|---|
| **YNAB** | A loan is an account holding the **balance owed + interest rate**; monthly interest = balance × rate / 12, taken out of each payment first. Credit cards are a separate account type with a payment category; interest goes to a "Credit Card Interest" category. |
| **Firefly III** | Liabilities (loan, debt, mortgage) have a rate and an interest period, but the app **does not calculate interest**: the user records it, as a split transaction (principal + interest). |
| **Quicken / Banktivity** | A loan payment is split: **principal = transfer to the loan account, interest = an expense category**. |
| **Money Lover** | A "credit wallet" (limit, balance, reminder before the payment date) and a debt book with reminders. I found no automatic interest calculation. |

Lessons: (1) everyone splits a payment into **principal (moves the debt) + interest (a cost)**;
(2) apps that calculate interest only **estimate** it, and the real amount comes from the bank;
(3) a credit card is an **account you spend from**, not a loan you receive money from.

## 2. How it fits the app today

The app already has the pieces this needs:

- **Lent & debt** (`LoanKind`): "I borrowed" raises the balance, "I paid back" lowers it, and
  neither counts as income or spending. Debt is shown next to the balance, not subtracted from it.
  A bank loan's **disbursement and principal repayments are exactly these entries**.
- **Accounts + transfers** (v0.8): a credit card can be an **account** you spend from, and paying
  the card bill is a **transfer** from the bank account to the card.
- **Categories / budgets**: interest and fees should be **spending** (a real cost) in their own
  category, so they appear in Month / Year, budgets and the export without new code there.
  The seeded "Debt pay" category shows the user has so far recorded debt payments as spending.
- **BalanceCalculator** already keeps lent / debt entries out of income and spending (`loanNet`),
  so principal rows need no change in the stats or the Excel export.
- **Daily reminder** (`Reminder.kt`, the only place with alarms) can also say "Car loan: 14.200.000 ₫
  due on 05/01". This needs no new permission.

Pitfall: `observeLoanTotals` groups every lent / debt row by `personId`. Bank-loan rows (no person)
would show up as "Unknown person" in Lent & debt unless that query leaves them out
(`AND bankLoanId IS NULL`).

## 3. Design

### 3.1 Two kinds of credit, two models

| | Bank / finance loan | Credit card |
|---|---|---|
| Modelled as | A new **loan** record (lender, terms, rate periods) whose entries are lent / debt and spending rows | An **account** of kind *credit card* (its balance is negative = owed) |
| Getting the money | Disbursement = "I borrowed" into an account (balance ↑, not income) | Spending on the card = normal spending from the card account (balance ↓ at purchase) |
| Paying | Principal = "I paid back" (balance ↓, not spending) + interest = spending (category "Loan interest") + fees = spending | Transfer bank → card (total unchanged) + interest / fees = spending on the card |
| In the Home balance | Like person debts: **not subtracted**; shown in a "Loans & credit" card | **Included**: card spending already lowered the balance; the card shows as a negative account line |

Why they differ: a loan hands you cash (so receiving it raises the balance, as "I borrowed" does
today), while a card lets you spend before paying (the spending is real on the day you buy).
Both keep the rule the app already follows: **balance = starting balance + income − spending ±
lent / debt**, and every amount is counted once.

### 3.2 Data (database v6)

```
bank_loans
  id, name ("Car loan"), lender ("VPBank"), principal (VND),
  startEpochDay (disbursement), termMonths, method (EQUAL_PRINCIPAL | ANNUITY | FLAT | INTEREST_ONLY),
  paymentDay (1–31), firstPaymentEpochDay,
  dayCount (ACTUAL_365 | MONTHLY): interest by actual days /365, or rate / 12 per month,
  openingPrincipal (null = new loan; set = loan taken before tracking: remaining principal on startEpochDay,
                    no disbursement entry, like a person's initialDebt),
  accountId (default paying account), interestCategoryId, feeCategoryId,
  closed, archived, note

bank_loan_rates                       -- fixed, promotional, then floating
  id, loanId, fromEpochDay, annualRateBp (basis points: 10.50% = 1050; Int, never Double)

transactions  (+ 2 columns)
  bankLoanId    : which loan the row belongs to (disbursement, principal, interest, fee)
  installmentNo : which installment of the schedule this row pays; null = extra / prepayment
```

- Disbursement: `loan = BORROW`, `bankLoanId`, `accountId` = the account it went into.
- One payment = 2 or 3 rows saved in one database transaction with the same `installmentNo`:
  principal (`loan = DEBT_REPAID`), interest (spending, "Loan interest" category), fee (optional).
- Credit card: `accounts` gains `kind` (CASH | CREDIT_CARD), `creditLimit`, `statementDay`,
  `dueDay`, `annualRateBp`, `minPaymentPercent`, `minPaymentAmount`. A card's starting balance may
  be negative (owed when tracking starts).

Nothing derived (the schedule, the remaining principal) is stored: it is computed from the terms,
the rate periods and the rows actually recorded. This follows how stats work today, and later
fixes need no data migration.

### 3.3 Calculation (pure Kotlin, JVM-tested, like `BalanceCalculator`)

`LoanSchedule.of(loan, rates, payments, today)` → a list of installments
(no, due date, principal, interest, total, remaining, status = PAID | DUE | OVERDUE | UPCOMING), plus
totals (borrowed, principal paid, remaining, interest paid, interest still to come, payoff date).

- **Equal principal**: principal = P / n; interest = remaining × rate × days / 365 (or rate / 12).
- **Annuity**: payment from `PMT = P·i / (1 − (1+i)^−n)`; worked out again from the remaining
  principal and remaining months whenever the rate or principal changes.
- **Flat**: interest = P × rate / 12 every month; the loan screen also shows the **effective
  yearly rate** (IRR of the cash flows), so "1.5%/month flat" can be compared with a bank's
  reducing-balance rate.
- **Interest only**: interest every month; principal in the last installment.
- **Rate periods**: interest for a period that spans a rate change is split by days.
- **Actual amounts win**: the schedule is a **forecast**. When a payment is recorded with the
  bank's real figures, later installments are computed from the real remaining principal.
- VND has no decimals: each installment is rounded half up, and the last one takes the rounding
  difference, so the principal parts add up exactly to the amount borrowed.
- **Prepayment**: record extra principal (+ fee); choose "shorter term, same payment" or "same
  term, lower payment"; the schedule follows.
- **Overdue**: an installment not recorded by its due date shows as overdue. A penalty is entered
  as a fee; no legal caps are built in, since they changed in 2025 and I could not confirm them.

Credit card (`CardStatement.of(cardRows, statementDay, dueDay)`): statement balance, due date,
minimum payment, how much is paid so far, and "interest-free if paid in full by …". Interest is
**not invented**: when a statement has interest, the user records it (the app may suggest an
estimate: unpaid × rate × days / 365).

### 3.4 Screens

- **Home → "Loans & credit" card** (only when there is a loan or card): total owed on loans,
  each card's amount owed, the next payment (date + amount), overdue in red. Tap → Loans screen.
- **Loans screen**: each loan (name, remaining principal, progress bar, next payment) and each card
  (owed, statement due, minimum). Add loan.
- **Add loan** (one scrolling form, plain words):
  amount · date · term · payment day · rate ("fixed X% for N months, then Y% (estimate)") ·
  method (each with a one-line explanation and a **preview of the first and last payment and
  the total interest**) · where the money went (into an account / straight to the seller /
  "I already have this loan" → remaining principal) · account it is paid from.
- **Loan detail**: summary (borrowed, paid, remaining, interest paid / still to come, payoff
  date), the schedule (paid rows ticked, the next one highlighted), and buttons: **Record payment**
  (pre-filled from the schedule, every amount editable to match the bank's message), **Prepay**,
  **Rate change**, Edit, Close loan.
- **Lists** (Home, Day, History): a payment shows as "Car loan · payment 5/36" with the principal
  and interest rows; History gets a "Loans" filter.
- **Daily reminder**: mentions loan or card payments due in the next 3 days.
- **Export / backup**: interest is a spending category column automatically; principal is in the
  existing "Lent / debt" column; backup v5 adds `bank_loans` and `bank_loan_rates` (and must be
  added to `BackupCodec.TABLES`, which a test enforces).

### 3.5 Phases

| Phase | Scope |
|---|---|
| **L1** | Bank / finance loans: terms, the 4 methods, rate periods, schedule, record payment (principal + interest + fee), Home card, loan screens, backup, migration 5→6, Lent & debt query fix |
| **L2** | Prepayment (shorter term / lower payment), effective yearly rate for flat loans, due-payment line in the daily reminder |
| **L3** | Credit card accounts: limit, statement / due day, statement summary, minimum payment, pay-card shortcut, cash-advance fee |
| **L4** | Card installment conversion, overdue penalty estimate, "what if I prepay X" simulator |

Tests: schedule maths against the examples above (100M / 12% / 12 months → 6.5M interest with
equal principal, 12M flat; 500,000 / 14% / 24 months → 24,006.44 annuity), rounding adds up
exactly, rate change in the middle of a period, re-amortizing after a prepayment, migration 5→6,
backup round trip, and Lent & debt totals unchanged by bank-loan rows.

## 4. Decisions to confirm before building

1. **Interest is spending** (category "Loan interest", in budgets and the Month / Year views).
   Recommended: yes. Principal is not spending (it was money borrowed, not earned).
2. **Loan straight to the seller** (house, car): record the purchase as spending (the whole
   amount in that month) or only the debt? Recommended: ask per loan, default "only the debt", or
   the month of purchase would show a very large spending.
3. **Credit card spending lowers the balance on the day of purchase** (card = negative account).
   Recommended: yes.
4. **Payments: confirm each one** (pre-filled) **or add them automatically** on the due date like
   repeating transactions? Recommended: confirm, because real amounts differ from the schedule
   (actual days, floating rate).
5. Start with **L1 (bank loans)**, credit cards later?

## Sources

- Interest methods: [Techcombank](https://techcombank.com/thong-tin/blog/cach-tinh-lai-vay-ngan-hang),
  [MoMo](https://www.momo.vn/vay-nhanh/blog/cach-tinh-lai-suat-vay-ngan-hang-don-gian-va-chinh-xac-nhat-1314),
  [Người Quan Sát](https://nguoiquansat.vn/cach-tinh-lai-suat-vay-ngan-hang-de-khong-bi-nang-no-206726.html),
  [Home Credit](https://www.homecredit.vn/blog/so-sanh-lai-suat-du-no-goc-vs-giam-dan-clx),
  [Báo Đầu tư](https://baodautu.vn/vay-tra-gop-cach-tinh-lai-suat-nao-co-loi-cho-nguoi-lao-dong-d193296.html),
  [VIB](https://www.vib.com.vn/vn/cam-nang/vay/vay-the-chap/cach-tinh-lai-suat-vay-ngan-hang),
  [VPBank](https://www.vpbank.com.vn/bi-kip-va-chia-se/retail-story-and-tips/loans-category/cach-tinh-lai-suat-vay-ngan-hang-theo-nam)
- Annuity formula: [Wikipedia: Amortization calculator](https://en.wikipedia.org/wiki/Amortization_calculator),
  [OpenStax: Loan amortization](https://openstax.org/books/principles-finance/pages/8-3-loan-amortization),
  [Pearson calculator](https://www.pearson.com/channels/calculators/amortization-calculator),
  [UBC worked example](https://blogs.ubc.ca/financefundamentals/files/2020/05/vid8.pdf)
- 365-day year (Circular 14/2017): [Luật Minh Khuê](https://luatminhkhue.vn/cach-tinh-lai-suat-moi-bo-quy-uoc-1-nam-co-360-ngay.aspx),
  [VnEconomy](https://vneconomy.vn/chot-cach-tinh-lai-suat-ngan-hang-theo-nam-365-ngay.htm),
  [English text listing](https://english.luatvietnam.vn/circular-no-14-2017-tt-nhnn-dated-september-29-2017-of-the-state-bank-of-vietnam-on-methods-of-calculating-interest-on-depositing-and-credit-extens-117592-Doc1.html),
  [HSBC notice](https://www.Hsbc.com.vn/content/dam/hsbc/hbvn/documents/vi/help/news-announcement/order-collection-vn.pdf)
- Overdue interest (Circular 39/2016): [Tạp chí Công Thương](https://tapchicongthuong.vn/nhung-diem-moi-ve-hoat-dong-cho-vay-ap-dung-tai-cac-to-chuc-tin-dung-cua-thong-tu-so-39-2016-tt-nhnn-27116.htm),
  [Thư viện Pháp luật](https://thuvienphapluat.vn/phap-luat/no-qua-han-khoan-vay-ngan-hang-thi-phai-chiu-trach-nhiem-gi-no-qua-han-ma-bay-gio-tra-thi-co-bi-pha-24316.html),
  [LuatVietnam](https://luatvietnam.vn/tai-chinh/thong-tu-39-2016-tt-nhnn-ngan-hang-nha-nuoc-viet-nam-112177-d1.html)
- Promotional / floating home-loan rates: [VIB](https://www.vib.com.vn/vn/cam-nang/vay/vay-the-chap/lai-suat-mua-nha),
  [Batdongsan wiki](https://wiki.batdongsan.com.vn/wiki/lai-suat-tha-noi-la-gi-110138),
  [Tiền Phong](https://tienphong.vn/nguoi-mua-nha-chay-dua-tra-no-ngan-hang-truoc-khi-het-uu-dai-lai-suat-post1892218.tpo),
  [VTC News](https://vtcnews.vn/giai-phap-giup-nguoi-mua-nha-tranh-rui-ro-lai-vay-tha-noi-15-nam-ar992176.html)
- Credit cards: [MoMo: card interest](https://www.momo.vn/blog/lai-suat-the-tin-dung-duoc-tinh-nhu-the-nao-c116dt1370),
  [VPBank: 45 days](https://www.vpbank.com.vn/bi-kip-va-chia-se/retail-story-and-tips/credit-card-category/the-tin-dung-mien-lai-45-ngay),
  [Techcombank: 55 days](https://techcombank.com/thong-tin/blog/the-tin-dung-mien-lai-55-ngay),
  [Techcombank: cash fee](https://techcombank.com/thong-tin/blog/phi-rut-tien-mat-the-tin-dung),
  [MoMo: cash withdrawal](https://www.momo.vn/tai-chinh/blog/rut-tien-the-tin-dung-5148),
  [MoMo: minimum payment](https://www.momo.vn/tai-chinh/blog/thanh-toan-toi-thieu-the-tin-dung-la-gi-5179),
  [Home Credit fee table 2023](https://www.homecredit.vn/upload/20231101-Credit-Card-Tariff.pdf),
  [Home Credit fee table 06/2025](https://homecredit.vn/upload/CCX_Bieuphi_062025_dd000ee4b4.pdf),
  [Techcombank installments](https://techcombank.com/khach-hang-ca-nhan/chi-tieu/the/the-tin-dung/tra-gop)
- Other apps: [YNAB loan accounts](https://support.ynab.com/en_us/loan-accounts-a-guide-HkNSkPHJi.md),
  [YNAB interest in loans](https://support.ynab.com/en_us/handling-interest-in-loan-accounts-a-guide-r1Y17LAkj.md),
  [YNAB credit card payments](https://support.ynab.com/en_us/credit-card-payments-a-guide-r1_506Q1j.md),
  [Firefly III liabilities](https://docs.firefly-iii.org/how-to/firefly-iii/finances/liabilities/),
  [Firefly III mortgage](https://docs.firefly-iii.org/tutorials/finances/mortgage/),
  [Quicken community](https://community.quicken.com/discussion/7964220/budgeting-a-mortgage-payment-principal-transfer-to-paydown-loan-interest),
  [Banktivity loans](https://www.banktivity.com/help/v9/accounts/loans.php),
  [Money Lover credit wallet](https://note.moneylover.me/feature_creditwallet_en/),
  [Money Lover debts & loans](https://note.moneylover.me/how-to-manage-personal-loans/)
