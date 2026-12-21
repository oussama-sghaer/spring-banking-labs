# Chapter 4: How to undo a cake

> 30 minutes, reading and drawing. No code. Take paper: you will draw a state machine.

## 4.1 The party with no courier

Mia's party needs two partners: the bakery bakes, the courier brings. On Saturday the bakery says yes, and
starts baking. Then the courier says: "Sorry, no driver."

What now? In one database you would say `rollback`. But the bakery is another company. Its transaction was
committed an hour ago. The oven is warm.

You cannot make it un-happen. You can only do **something new** that puts things right: call the bakery and
cancel the cake.

That is a **saga**: a long piece of work, split into small steps. Each step is a normal transaction in one
system. If a later step fails, you run **compensations** for the steps before it.

| | Rollback | Compensation |
|---|---|---|
| Who does it? | The database | Your own code |
| When? | Before the commit | After the commit, perhaps hours later |
| What is left? | No trace | A trace: "ordered" and "cancelled" |
| Example at a bank | The row was never there | A refund: two lines on the account statement |

The last line surprises people. A refund is not "delete the debit". The customer sees both. Accountants *want*
to see both.

## 4.2 Not every step can be undone

Put your steps in the right order. Ask for each one: can I undo it?

| Step | Undo | |
|---|---|---|
| Reserve a cake | Cancel the reservation | Easy |
| Charge the card | Refund | Possible, but the customer notices |
| Send an e-mail "Your party is confirmed!" | Send "Sorry…" | Embarrassing |
| Light the candles | | Impossible |

So: **first the steps that you can undo, last the steps that you cannot.** Somewhere there is a point where you
do not go back any more. It is called the **pivot**. After it, the saga can only go forward, and a failing step
is repeated until it works.

<details>
<summary><b>Predict first:</b> the café sends the e-mail "confirmed!" right after the bakery says yes. What is wrong?</summary>

The courier can still say no. An e-mail cannot be undone, so it belongs after the last step that can fail.
</details>

## 4.3 Draw the states

A saga lives for minutes or days. The app will be restarted in between. So the saga must be **written down**:
one row with a state. Here is ours:

```mermaid
stateDiagram-v2
    [*] --> CAKE_REQUESTED: Mia orders / send BAKE
    CAKE_REQUESTED --> COURIER_REQUESTED: bakery yes / send DELIVER
    CAKE_REQUESTED --> DECLINED: bakery no
    COURIER_REQUESTED --> CONFIRMED: courier yes
    COURIER_REQUESTED --> CANCELLING_CAKE: courier no / send CANCEL_CAKE
    CANCELLING_CAKE --> CANCELLED: bakery confirms
    CANCELLING_CAKE --> NEEDS_HELP: bakery says no
```

Read an arrow like this: *when* this answer comes (left of the `/`), change the state *and* send this command
(right of the `/`).

Four things to notice:

1. **The names say what we are waiting for.** `COURIER_REQUESTED` is better than `STEP_2`.
2. **If the bakery says no, nothing has to be undone.** Nothing had happened yet.
3. **There is more than one end.** `DECLINED` and `CANCELLED` are normal results, not errors.
4. **`NEEDS_HELP` exists.** What if the undo itself fails? Try again a few times. Then stop, and call a person.
   A saga without such a state pretends that this never happens.

**Your turn, on paper.** Close this page and draw the diagram for a hotel booking: reserve a room, charge the
card, order the airport taxi. The taxi company says no. Is that a reason to cancel the holiday? (There is no
correct answer. It is a *business* question. A good developer asks it.)

## 4.4 Who is the boss? Orchestration and choreography

There are two ways to organise the steps.

**Orchestration**: there is a conductor. The café sends *commands* ("bake!"), receives *answers*, and decides
what comes next.

**Choreography**: there is no conductor. Everybody listens and reacts, like dancers who know the music. The
bakery hears "party ordered" and bakes. The courier hears "cake baked" and drives.

| | Orchestration | Choreography |
|---|---|---|
| Where is the process? | In one class | Nowhere. Spread over all the services |
| "Where is Mia's party now?" | One query | Ask four teams |
| Add a new step | Change the conductor | Change who listens to whom |
| Risk | The conductor knows too much | Nobody understands the whole |
| Good for | Money, many steps, auditors | Two or three simple steps |

Banks usually choose orchestration when money moves, because somebody will ask "where is this transfer now?",
and "it depends" is not an answer. This lab uses it too.

## 4.5 What a saga does not give you

A database transaction is also **isolated**: nobody sees half-finished work. A saga is not. Between the first
and the last step, *everybody can see the middle*. The cake is reserved and the party is not confirmed.

So be honest in what you show. "Your party is being prepared" is right. "Confirmed" is a lie. At a bank you know
this from your own account: *pending*.

<details>
<summary><b>Think:</b> a customer cancels the party while the state is <code>COURIER_REQUESTED</code>. What should happen?</summary>

You cannot simply delete the row: an answer from the courier is on its way, and it will find no party. You need
a new arrow in your diagram, and perhaps a new state. This is why you draw *before* you code. On paper it costs
two minutes.
</details>

## 4.6 Do you need one?

A saga is work. Before you build one, ask whether the data could live in **one** service with **one** database.
Then it is one `@Transactional` method, and you can go home. Many sagas exist only because somebody cut the
services in the wrong place.

In the exercise the cut is given: the accounts belong to another service, and you cannot touch its database.

## Say it in your own words

1. Why is a refund not a rollback? (4.1)
2. In which order do you put the steps of a saga, and what is the pivot? (4.2)
3. What do you do when a compensation fails? (4.3)
4. Why do banks like orchestration for transfers? (4.4)
5. Which property of a transaction does a saga lose? (4.5)

Now look at the state diagram that you need for the bank. It has the same number of arrows as ours, and other
names:

```mermaid
stateDiagram-v2
    [*] --> STARTED: transfer accepted / DEBIT
    STARTED --> DEBITED: DEBIT ok / CREDIT
    STARTED --> REJECTED: DEBIT failed
    DEBITED --> COMPLETED: CREDIT ok
    DEBITED --> COMPENSATING: CREDIT failed / REFUND
    COMPENSATING --> COMPENSATED: REFUND ok
    COMPENSATING --> COMPENSATION_FAILED: REFUND failed, a person must help
```

Can you point at the pivot?

Next: [Chapter 5, play the bakery](05-play-the-bakery.md)
