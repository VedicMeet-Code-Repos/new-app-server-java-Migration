# Next bounded source-parity review: consultant wallet and payout history

17 November 2026. Read-only discovery; no history code changes or test execution
for this follow-up. It is separate from spec67 wallet overview and spec68 HTTP
account identity. Full migration and financial release remain NO-GO.

## Source and flow

Pinned cached Node `735a12d3fe1001453d4e97cc58448fa77a7cd2f1`:
consultant mobile wallet/history caller (exact reachable screen still to verify)
→ GET `/api/v1/cons/wallet-history` → consultant auth →
`utils/classes/consultant-service.js:3468 walletHistory(user, req.query)` →
master PG/TDS settings and seven-month wallet_transactions read → monthly and
optional day-wise summaries. No route Joi validator is attached. Success and
failure use HTTP200; failure body is `{code:500,success:false,message,result:{}}`.
Java handler is `ConsultantMobileController.walletHistory` and read service is
`ConsultantWalletReadService.walletHistory`. No Redis clock, money mutation,
provider call or notification belongs to this read flow.

Payout-history logic is directly in the same Node consultant router, not a
same-named service method. It reads ConsultantPayout, chooses the first truthy
payOutDate / settlementPeriod.endDate / startDate, filters a six-calendar-month
window and returns the original documents in reverse-date order. Its date
constructor uses the Node runtime timezone; do not assume the IST calendar used
by the separate wallet-history method. Verify the target runtime timezone.

## Confirmed static differences to reproduce before changing Java

- Node checks `transactionType === 0` / `=== 1`; Java calls Number.intValue().
  Fractional values can be classified as a different type instead of ignored.
- Node handles exact lowercase `wallet_refund` before lowercasing the other
  credit buckets. Java lowercases before this special case, changing uppercase
  refund handling. Exact lowercase `payout` exclusion also differs for debits.
- Node counts an order ID only when JavaScript-truthy. Java counts every non-null
  ID, including false, numeric zero and empty strings. Object/array/string
  coercion and Set deduplication need explicit source observations as well.
- Node applies JavaScript binary-double toFixed(2) at the specified ladder
  stages. Java BigDecimal.valueOf(...), HALF_UP can differ at values such as
  2.675. Do not copy the wallet-overview output types blindly: history converts
  its fixed decimals back to numbers, while overview has fee strings.
- Source rate fallback is JavaScript `value || default`: numeric zero differs
  from string "0". Existing Java orDefault treats both as fallback.
- Source amount coercion is `Number(coins) || 0`, not simply Double.parseDouble.
  Test boolean, hex-string, malformed, infinity and NaN/JSON behavior against
  the method rather than inventing a new stored-data normalization rule.
- Source optional month input uses truthiness, split and parseInt, not strict
  YearMonth.parse. Test missing, empty, malformed, leading-number, repeated,
  array and object input plus the exact route error envelope.
- Node reads master rates before the transaction read; Java reads them after.
  Query/read order and exact BSON boundaries should be captured in the oracle.
- Payout fallback uses truthiness, whereas Java currently falls back only on
  null. Date string parsing, invalid dates and UTC/IST cutoff behavior require
  independent source observations and original-document preservation checks.

## Safe implementation/verification order

1. Pin/extract only the source methods and route; no Node bootstrap/configuration.
2. Generate fixed-clock source outcomes and ordered BSON queries with in-memory
   stubs. Verify byte provenance and input shape, not a rewritten expected formula.
3. Add red service and real HTTP-boundary regressions; keep all money writes and
   transports mocked/off. Test month boundaries, IST midnight and year rollover.
4. Implement only confirmed read mismatches. Preserve unrelated overview work,
   source HTTP contracts, unknown-query handling and raw money-data types.
5. Test default/mock suite on a frozen combined copy and compare all merged paths.
   Compile native cases, but do not run them until an authorized isolated Mongo/
   Redis environment is available. Docker remains stopped by user decision.
6. Separate query-performance/index/load testing from behavior parity. These
   corrections do not prove capacity, real datastore execution or payout safety.
