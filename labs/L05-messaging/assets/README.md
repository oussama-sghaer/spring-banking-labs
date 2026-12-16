# L05 assets

`payment-events.jsonl`: 753 payment outcome events derived from the LedgerFlow sample dataset
(`data/sample/transactions.csv` + `accounts.csv`, seed 42): every `SEPA_OUT` payment, with the
owning customer. Fake people and accounts. Nothing here is real data.

Each line is `{"routingKey": "...", "body": "<the message body as a string>"}`. Publish `body` to the
topic exchange `payments.events` with `routingKey`.

| Lines | Routing key | What | Expected |
|---|---|---|---|
| 688 | `payment.booked.<sepa\|instant\|swift>` | booked payments | `audit.all` only |
| 60 | `payment.rejected.<scheme>` | planted rejections (`DAILY_LIMIT`, `INSTANT_LIMIT`, `INSUFFICIENT_FUNDS`, `ACCOUNT_CLOSED`) | `audit.all` + one notification each on `notify.email`, `notify.push`, and an SMS on JMS `sms.outbound` |
| 5 | `payment.rejected.sepa` | planted poison bodies (`POISON-1` … `POISON-5`, not JSON) | `audit.all` + `notifications.rejected.dlq` after 3 redeliveries |

Totals after one replay on empty queues: `audit.all` 753, `notify.email` 60, `notify.push` 60,
`sms.outbound` 60, `notifications.rejected.dlq` 5. Publish quickly from a small script:

```bash
# with the compose stack up and your app running (it declares the topology)
while IFS= read -r line; do
  rk=$(jq -r .routingKey <<<"$line"); body=$(jq -r .body <<<"$line")
  curl -s -u lab:lab-local -H "content-type: application/json" \
    -d "$(jq -n --arg rk "$rk" --arg b "$body" '{properties:{},routing_key:$rk,payload:$b,payload_encoding:"string"}')" \
    http://localhost:15672/api/exchanges/%2F/payments.events/publish > /dev/null
done < assets/payment-events.jsonl
```
