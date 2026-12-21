# Chapter 1: Redis with your bare hands

> 30 minutes, with a terminal. No Java. Five commands are enough for this whole lab.

## 1.1 The board on the wall

"How much is a latte?" People ask it two hundred times a day. The answer is in the office, in a folder, on a
shelf. Nobody would walk to the office two hundred times. You write it on a **board on the wall**.

The folder is the truth. The board is fast. **Redis is the board.**

| | PostgreSQL (the folder) | Redis (the board) |
|---|---|---|
| Lives | On disk | In memory |
| Good at | Truth, relations, questions like "all orders over €20" | One value for one name, very fast |
| Shape | Tables | A giant map: key → value |
| If the power goes off | Everything is there | Perhaps not everything (chapter 5) |

Why not a simple `HashMap` in your app? Because you run three copies of the app. Then you have three boards, and
one of them says €4.00 while another says €4.50. Redis is **one** board for all of them.

## 1.2 Hello, Redis

```bash
cd labs/L06-redis
docker compose up -d
docker compose exec redis redis-cli
```

You are now talking to Redis. (If Git Bash complains that "the input device is not a TTY", write `winpty` in
front of the last command.)

```
127.0.0.1:6379> set price:latte 400
OK
127.0.0.1:6379> get price:latte
"400"
127.0.0.1:6379> get price:tea
(nil)
127.0.0.1:6379> del price:latte
(integer) 1
```

`(nil)` means "I do not have it". It does **not** mean "it does not exist". The board only knows what somebody
wrote on it. Keep this difference in mind, it is the heart of chapter 2.

The colon in `price:latte` has no special meaning for Redis. It is a habit of people: kind of thing first, then
the name. Without it, a customer called `latte` and a drink called `latte` would share one key.

## 1.3 Ink that disappears

Each key can have an end date. That is called the **TTL**, *time to live*:

```
> set price:latte 400 ex 10
OK
> ttl price:latte
(integer) 8
```

Wait ten seconds:

```
> get price:latte
(nil)
```

| `ttl` says | Meaning |
|---|---|
| a positive number | Seconds left |
| `-1` | The key exists, and it has **no** end |
| `-2` | The key does not exist |

Remember `-1`. When you see it in this lab, you have found a bug. A board on which nothing is ever wiped is full
one day.

<details>
<summary><b>Predict first:</b> a key has 8 seconds left. You run a normal <code>set price:latte 450</code>, without <code>ex</code>. What does <code>ttl</code> say?</summary>

`-1`. A new `set` throws the old end date away! If you want to change the value and keep the end date, say so:
`set price:latte 450 keepttl`. This small detail will matter in chapter 4.
</details>

## 1.4 Counting without mistakes

```
> incr visits:mia
(integer) 1
> incr visits:mia
(integer) 2
```

`incr` adds one, and creates the key if it is not there. You could do the same in Java: read 2, add 1, write 3.

<details>
<summary><b>Predict first:</b> two apps do "read, add one, write" at the same moment. What goes wrong?</summary>

Both read 2. Both write 3. One visit is lost. This is called a **race condition**, and it hides very well: it
never happens on your laptop, and it happens every Friday evening in production.

`incr` is one single command. Redis runs commands **one after the other**, never two at the same time. So
nothing can happen *between* reading and writing. We say that the command is **atomic**.
</details>

This is also the reason why Redis is easy to reason about. It has one queue and one worker for commands. It is
still very fast, because everything is in memory and each command is tiny.

It has a dark side too: one slow command makes *everybody* wait. That is why you never run `keys *` on a real
system. It reads every key while the whole queue stands still. Use `scan` instead, which works in small bites.

## 1.5 First come, first served

One more command, the cleverest of the five:

```
> set table:7 mia nx ex 60
OK
> set table:7 tom nx ex 60
(nil)
> get table:7
"mia"
```

`nx` means "only if it does **n**ot e**x**ist". Mia gets table 7. Tom gets `(nil)`: too late. One question and one
action, in a single atomic step.

Compare it with the way people do it without thinking:

```
is table 7 free?   → yes                    is table 7 free?   → yes
write "mia"                                 write "tom"
```

Two guests, one table, a bad evening. **"Look first, then act" is broken as soon as two people do it at the same
time.** Chapter 4 is about this, with real orders.

## 1.6 Your toolbox

| Command | In words | Chapter |
|---|---|---|
| `set k v ex 60`, `get k` | Write for a minute, read | 2 |
| `del k` | Wipe it | 2 |
| `incr k`, `expire k 60` | Count, and set an end | 3 |
| `ttl k` | How long still? | 3 |
| `set k v nx ex 60` | Claim it, if nobody has it | 4 |

Redis can do much more: lists, sets, sorted sets, streams. You do not need them to be useful. Leave with `exit`.

## Say it in your own words

1. Why is Redis better than a `HashMap` when you have three copies of the app? (1.1)
2. What does `(nil)` *not* tell you? (1.2)
3. What do the TTLs `-1` and `-2` mean? (1.3)
4. What does "atomic" mean, and why is `incr` atomic? (1.4)

Next: [Chapter 2, the board on the wall: caching](02-the-cache.md)
