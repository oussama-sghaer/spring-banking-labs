# Chapter 1: Why events?

> 25 minutes, only reading. No code yet, and no bank: you are back in the café.

## 1.1 The café that could not sell coffee

The café grew. When Mia buys a latte, the till now has to tell four others:

```mermaid
sequenceDiagram
    participant T as Till
    participant B as Bar screen
    participant L as Loyalty card
    participant S as Stock
    participant N as Newsletter
    T->>B: new order (50 ms)
    T->>L: add a stamp (80 ms)
    T->>S: one milk less (60 ms)
    T->>N: send "thank you" (3,000 ms, it is having a bad day)
    Note over T: Mia waits more than 3 seconds to pay
```

One morning the newsletter service is down, and nobody can buy coffee. Read that again. **You cannot sell
coffee because a newsletter is broken.**

The till calls each service and waits for the answer. That is a *synchronous* call, and you built that kind
of API in L02. It is the right tool when you need the answer now. Here it has three problems:

| Problem | In the café |
|---|---|
| **Slow adds up** | The customer waits for the sum of all four |
| **Failure spreads** | One broken service breaks the sale |
| **The till knows too much** | A fifth service means changing and redeploying the till |

## 1.2 Write it down, do not call everybody

The new way: the till writes one line in a book on the counter.

> *09:14, order ORD-1, Mia, one latte.*

Then it serves the next customer. The bar, the loyalty service and the stock each read the book **when they
are ready**. If the newsletter is ill for two days, the book waits. When it comes back, it continues from the
line where it stopped. And a fifth reader can start tomorrow without the till ever knowing.

That book is Kafka.

```mermaid
flowchart LR
    T[Till] -->|writes| K[("orders.placed<br/>(the book)")]
    K --> B[Bar screen]
    K --> L[Loyalty card]
    K --> S[Stock]
    K -.->|"two days late, no problem"| N[Newsletter]
```

A line in the book is an **event**: a fact that has *already happened*. So its name is in the past tense:
`order placed`, not `place order`.

| | Command | Event |
|---|---|---|
| Says | "Do this!" | "This happened" |
| Name | `PlaceOrder` | `OrderPlaced` |
| Can be refused? | Yes | No. It is already true |
| Receiver | One, and the sender knows it | Zero or many, and the sender does not care |

## 1.3 A book, not a letterbox

Many people think Kafka is a queue, like a letterbox: take the letter out, and it is gone. It is not.

| | Queue (RabbitMQ, lab L05) | Log (Kafka) |
|---|---|---|
| Picture | Letterbox | Book |
| After reading | The message is removed | The line **stays**, for days or for ever |
| Who remembers what was read? | The broker | Each group of readers has its own **bookmark** |
| Read it all again? | No | Yes: move the bookmark back |

The last line is a superpower. Did the loyalty service have a bug since Monday? Fix it, move its bookmark back
to Monday, and read again. That is called a **replay**.

## 1.4 Nothing is free

<details>
<summary><b>Predict first:</b> Mia pays, and opens her loyalty app one second later. What might she see?</summary>

Perhaps the old number of stamps. The till has finished, but the loyalty service has not read the line yet.
This is called **eventual consistency**: everybody will agree in the end, but not at the same instant.
</details>

The full price list:

1. **Late.** The readers are a little behind. Usually milliseconds, sometimes hours.
2. **Twice.** Sometimes a reader gets the same line again (chapter 5). Two stamps for one coffee is funny. Two
   payments for one invoice is not.
3. **Unreadable.** Somebody spills coffee on a line. What does the reader do: stop for ever? (Chapter 4.)
4. **Harder to follow.** There is no single call stack to look at when something goes wrong.

Numbers 2 and 3 are the real subject of this lab. Everybody can send an event. The interview question is what
happens when it arrives twice.

## 1.5 So when do I use what?

Ask one question: **do I need the answer before I can continue?**

| Situation | Choose |
|---|---|
| "Is this card valid?" while the customer waits | A call (REST) |
| "Show me the menu" | A call |
| "An order was placed", and five teams are interested | An event |
| "Send a receipt by e-mail" | An event: nobody should wait for that |
| Two small services, one team, little traffic | A call. Kafka is a system that somebody has to operate |

At the bank it is the same. A payment is requested once, and then the ledger, the fraud check, the
notifications and the reports all want to know.

## 1.6 The words you need

| Word | In the café |
|---|---|
| **Broker** | The building where the books are kept: a Kafka server |
| **Topic** | One book, with a name: `orders.placed` |
| **Record** | One line in it: a key, a value, a time |
| **Producer** | The one who writes |
| **Consumer** | The one who reads |
| **Offset** | The line number |

You may read about **ZooKeeper** in older articles. Kafka used to need it as a second system. Since Kafka 4.0
it is gone, and the brokers organise themselves. That mode is called **KRaft**. If a tutorial starts with
"first start ZooKeeper", it is old.

## Say it in your own words

1. Why could a broken newsletter stop the sale of coffee? (1.1)
2. Why is `OrderPlaced` a better event name than `PlaceOrder`? (1.2)
3. What happens to a Kafka record after it is read? (1.3)
4. Name two prices you pay for using events. (1.4)

Next: [Chapter 2, Kafka with your bare hands](02-kafka-by-hand.md)
