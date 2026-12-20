# Chapter 2: Kafka with your bare hands

> 40 minutes, with a terminal. No Java. When Spring hides all this in chapter 3, you will know what it hides.

## 2.1 Start it

In **Git Bash**, go to this lab's folder and start Kafka:

```bash
cd labs/L03-kafka
docker compose up -d
docker compose ps          # wait until kafka says "healthy"
```

Kafka brings its own command-line tools, inside the container. The full commands are long, so we define a
short helper. Paste these two lines (again in each new terminal, in this folder):

```bash
export MSYS_NO_PATHCONV=1
k() { local tool=$1; shift; docker compose exec -T kafka /opt/kafka/bin/$tool.sh --bootstrap-server localhost:9092 "$@"; }
```

The first line stops Git Bash from "helpfully" changing `/opt/kafka/…` into `C:/Program Files/Git/opt/kafka/…`.
The second means: `k something` runs the tool `something.sh` in the container, with the address filled in.

## 2.2 Make a topic

```bash
k kafka-topics --create --topic orders.placed --partitions 3
k kafka-topics --describe --topic orders.placed
```

```
Topic: orders.placed	PartitionCount: 3	ReplicationFactor: 1
	Topic: orders.placed	Partition: 0	Leader: 1	Replicas: 1
	Topic: orders.placed	Partition: 1	Leader: 1	Replicas: 1
	Topic: orders.placed	Partition: 2	Leader: 1	Replicas: 1
```

(Shortened. A warning about periods and underscores in the name is normal.)

Our book has three **partitions**. Think of three notebooks with one title. Why three? So that three people of
one team can read at the same time, each with a notebook of their own.

`ReplicationFactor: 1` means there is one copy. On your laptop, fine. In production you want 3, on three
machines, so that one can burn.

## 2.3 Write six orders

Each line below is `key:value`. The key is the customer.

```bash
k kafka-console-producer --topic orders.placed \
  --reader-property parse.key=true --reader-property key.separator=: <<'EOF'
mia:latte 1
tom:latte 2
mia:latte 3
zoe:latte 4
tom:latte 5
mia:latte 6
EOF
```

(Many tutorials write `--property`. It still works, but Kafka 4.4 warns that it will disappear.)

## 2.4 Read them, and be surprised

<details>
<summary><b>Predict first:</b> you read the topic from the beginning. In which order do the six lattes come out?</summary>

Not 1, 2, 3, 4, 5, 6! Run it:

```bash
k kafka-console-consumer --topic orders.placed --from-beginning --timeout-ms 8000 \
  --formatter-property print.key=true --formatter-property print.partition=true \
  --formatter-property print.offset=true
```

```
Partition:2	Offset:0	zoe	latte 4
Partition:1	Offset:0	mia	latte 1
Partition:1	Offset:1	mia	latte 3
Partition:1	Offset:2	mia	latte 6
Partition:0	Offset:0	tom	latte 2
Partition:0	Offset:1	tom	latte 5
```

Your partitions may come out in another order.
</details>

(`--timeout-ms` makes it stop when nothing new arrives. It ends with an ugly `TimeoutException`. That is only
its way of saying "I waited, there is nothing more". The line about a *rebalance protocol* is only advertising
for a newer option.)

Look at one customer at a time. Mia's lattes come out as 1, 3, 6: the right order. Tom's as 2, 5. But *between*
customers, the order is mixed.

**This is the most important rule of Kafka: order is guaranteed inside one partition, and only there.**

## 2.5 The key decides the partition

How did Kafka choose? It computes a number from the key, and takes the remainder after dividing by the number
of partitions:

```
partition = hash("mia") % 3 = 1
```

The same key always gives the same number. So all of Mia's orders land in the same notebook, one after the
other.

```mermaid
flowchart LR
    m1["mia: latte 1, 3, 6"] --> P1[("partition 1")]
    t["tom: latte 2, 5"] --> P0[("partition 0")]
    z["zoe: latte 4"] --> P2[("partition 2")]
```

So choosing a key means answering one question: **which events must stay in order with each other?**

| Key | Result |
|---|---|
| The customer | Each customer's orders stay in order. Different customers run in parallel |
| No key | Spread over the partitions. Fast, but no order between any two orders |
| The same word for everything | Perfect order, in one partition. The other two have nothing to do |
| The order number | "Order placed" and "order cancelled" stay in order for one order, not for one customer |

Imagine "Tom loads €10 on the card" and "Tom pays €4" in two different notebooks. The payment may be read
first, and it is refused because the card is empty. Now read the topics table in the exercise. Can you explain
why the bank chose that key?

**A trap for later:** if you change the number of partitions, `% 3` becomes `% 6`, and Mia may move to another
notebook. New events can then overtake old ones. So decide the number early, with some room to grow.

## 2.6 Bookmarks: consumer groups

A reader that wants to continue tomorrow needs a name. In Kafka that is the **consumer group**:

```bash
k kafka-console-consumer --topic orders.placed --group bar --from-beginning --timeout-ms 8000
k kafka-console-consumer --topic orders.placed --group bar --from-beginning --timeout-ms 8000
```

The first run shows six lattes. The second shows **nothing**, even with `--from-beginning`. The group `bar`
has a bookmark, and it stands at the end. `--from-beginning` only matters for a group with no bookmark yet.

Ask Kafka about it:

```bash
k kafka-consumer-groups --describe --group bar
```

```
Consumer group 'bar' has no active members.
GROUP  TOPIC          PARTITION  CURRENT-OFFSET  LOG-END-OFFSET  LAG
bar    orders.placed  0          2               2               0
bar    orders.placed  1          3               3               0
bar    orders.placed  2          1               1               0
```

| Column | Meaning |
|---|---|
| `CURRENT-OFFSET` | The bookmark: the next line to read |
| `LOG-END-OFFSET` | The next line that will be *written* |
| `LAG` | The difference: how far behind this group is |

Order three more lattes (repeat 2.3 with three other lines) and describe again. The lags now add up to 3.
Nobody reads for `bar` at the moment, so the work is piling up. **Lag is the number to watch in production**:
if it grows and never shrinks, your consumer is too slow, or dead.

<details>
<summary><b>Predict first:</b> a second team starts a group called <code>stock</code>. Does it get the lattes that <code>bar</code> already read?</summary>

Yes, all of them. Each group has its own bookmarks. The groups do not take anything away from each other.

- Different groups: **everybody gets everything** (bar, loyalty, stock).
- Same group: **the members share the work** (three bar staff, one notebook each).
</details>

## 2.7 The same thing with a mouse

Open http://localhost:8085. This is Kafka UI. Find the topic `orders.placed`, look at its messages, and see the
key, partition and offset of every latte. Then open the list of consumers and find the group `bar`. Use this
window in all the next chapters. Seeing the messages is worth ten log lines.

## 2.8 Clean the book

Our lattes are plain text. Chapter 3 wants JSON, so delete the topic. Chapter 3 will create a new one:

```bash
k kafka-topics --delete --topic orders.placed
```

## Say it in your own words

1. Between which events does Kafka guarantee the order? (2.4)
2. How do you choose a key? (2.5)
3. Why did the second run of the group `bar` show nothing? (2.6)
4. What does a lag of 5,000 tell you, and what do you want to know next? (2.6)

Next: [Chapter 3, the till and the loyalty card in Spring](03-producer-and-listener.md)
