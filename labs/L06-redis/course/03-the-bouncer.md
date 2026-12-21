# Chapter 3: The bouncer

> 35 minutes. How to say "not so fast" to a client, in the same way on every copy of your app.

## 3.1 Free cookies

The café gives away cookies. One guest comes back every second. After a minute the plate is empty, and the other
guests are angry. You need a **bouncer**: somebody at the door who counts.

APIs have the same guest. Sometimes it is a thief who tries a million passwords. Much more often it is an honest
client with a bug: an endless loop that asks for the balance 200 times a second. A **rate limiter** protects you
from both, and protects your good clients from the bad ones.

There is an official status code for it:

```
HTTP/1.1 429 Too Many Requests
Retry-After: 7
```

`Retry-After` is the polite part: "come back in 7 seconds". A good client waits. Without this header, it guesses,
and usually it guesses "at once".

## 3.2 Count per window

The simplest rule: **5 cookies per guest in 10 seconds**. The clock starts at the first cookie. When the 10
seconds are over, the count is wiped, and a new window starts at the next visit.

You have both commands from chapter 1: `incr` and `expire`.

```java
// Bouncer.java
@Component
class Bouncer {

    private static final int LIMIT = 5;
    private static final Duration WINDOW = Duration.ofSeconds(10);

    private final StringRedisTemplate redis;

    Bouncer(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Seconds the guest has to wait. 0 means: come in. */
    long secondsToWait(String guest) {
        String key = "cookies:" + guest;
        long visits = redis.opsForValue().increment(key);
        if (visits == 1) {
            redis.expire(key, WINDOW);
        }
        return visits <= LIMIT ? 0 : Math.max(1, redis.getExpire(key));
    }
}
```

```java
// CookieController.java
@RestController
class CookieController {

    private final Bouncer bouncer;

    CookieController(Bouncer bouncer) {
        this.bouncer = bouncer;
    }

    @GetMapping("/cafe/cookie")
    ResponseEntity<String> cookie(@RequestHeader("X-Guest") String guest) {
        long wait = bouncer.secondsToWait(guest);
        if (wait > 0) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, String.valueOf(wait)).build();
        }
        return ResponseEntity.ok("a cookie\n");
    }
}
```

```bash
for i in $(seq 7); do curl -s -o /dev/null -w '%{http_code} ' -H 'X-Guest: tom' localhost:8080/cafe/cookie; done
curl -s -i -H 'X-Guest: tom' localhost:8080/cafe/cookie | grep -iE 'HTTP|Retry'
```

```
200 200 200 200 200 429 429
HTTP/1.1 429
Retry-After: 10
```

Ask as `mia` at the same time: she gets her cookie. The key has the guest in it, so everybody has their own
count.

**Why `Math.max(1, …)`?** `getExpire` gives whole seconds. In the last half second it can say 0. "Come back in 0
seconds" is a bad advice from somebody who has just refused you.

## 3.3 Two doors, one bouncer

Start a **second copy** of the app on another port:

```bash
./gradlew :L06-redis:bootRun --args='--server.port=8081'
```

Wait ten seconds, then ask four times at each door:

```bash
for i in 1 2 3 4; do for p in 8080 8081; do
  curl -s -o /dev/null -w '%{http_code} ' -H 'X-Guest: tom' localhost:$p/cafe/cookie; done; done
```

<details>
<summary><b>Predict first:</b> how many cookies does Tom get, 5 or 8?</summary>

```
200 200 200 200 200 429 429 429
```

5\. The two copies share one counter. With a `HashMap` in each app he would get all 8, and with ten copies his
limit would be 50. That is the whole reason for putting the counter in Redis.
</details>

## 3.4 The gap between two commands

Look at the code again. `increment` is atomic. `expire` is atomic. But the **two together** are not.

<details>
<summary><b>Find the bug:</b> the app dies exactly between <code>increment</code> and <code>expire</code>. What happens to Tom?</summary>

The key exists with the value 1 and no end date. (You remember: `ttl` says `-1`.) The next visit makes it 2, so
`visits == 1` is never true again, and nobody ever sets the end. After five cookies, **Tom is locked out for
ever**. And it will take you a long time to find out why it is only Tom.
</details>

For the exercise, `incr` then `expire` is accepted. In production you close the gap. Redis can run a small script
(in the language Lua) as *one* atomic step:

```java
private static final RedisScript<Long> COUNT = RedisScript.of("""
        local visits = redis.call('incr', KEYS[1])
        if visits == 1 then redis.call('expire', KEYS[1], ARGV[1]) end
        return visits
        """, Long.class);
```

```java
long visits = redis.execute(COUNT, List.of(key), "10");
```

Nothing can happen between the lines of a script. It is the general answer to "I need two commands, but as one".

## 3.5 The burst at the edge

Our window has a weakness. Tom takes 1 cookie at second 0, and waits. At second 9.5 he takes 4 more. At second 10
the window ends, and at 10.1 he takes 5 more. That is **9 cookies in 0.6 seconds**, and he never broke the rule.

| Method | Idea | Price |
|---|---|---|
| **Fixed window** (ours) | Count, wipe, count again | Bursts at the edge |
| **Sliding window** | Remember the time of each visit, count the last 10 seconds | One entry per visit |
| **Token bucket** | A jar gets a new token every 2 seconds, at most 5. A cookie costs one token | More thinking |

For protecting an API, the fixed window is usually good enough. Know its weakness, and say it before the
interviewer does.

## 3.6 Where does the bouncer stand?

In the café he stands inside one controller method. The bank wants him in front of **every** request, and
copying these lines into each method would be a bad idea. Spring has a place in front of all controllers: a
**filter**. You met filters in L02, chapter 5, where Spring Security is built from them. The skeleton looks like
this:

```java
class SomeFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // look at the request here
        chain.doFilter(request, response);     // without this line, nobody ever reaches the controller
    }
}
```

There is no `ResponseEntity` in a filter. You write the status and the header on the `response` yourself, and you
do **not** call `chain.doFilter` when you refuse.

## 3.7 Who is the guest?

The counter is only as good as the name on it.

| Name | Problem |
|---|---|
| The IP address | A whole company, or a whole mobile network, can share one address. You lock out thousands |
| A header that the client writes itself | It can write another name each time |
| **The user or client in a checked token** | The best one. See L02 |

The lab uses a simple header, because it is about Redis and not about security. In a real system you take the
name from the token.

And the last question: **what if Redis is down?** Then nobody can count. Let everybody in ("fail open"), or
nobody ("fail closed")? For a cookie, and for most limiters, open: a missing counter should not close the shop.
For the login of a bank you might decide differently. Chapter 5 comes back to this.

## Say it in your own words

1. What do 429 and `Retry-After` tell a client? (3.1)
2. Why must the counter live outside the app? (3.3)
3. What happens if the app dies between `incr` and `expire`? (3.4)
4. How can a guest get almost twice the limit in a short time? (3.5)

You can now do **step 4** of [EXERCISE.md](../EXERCISE.md).

Next: [Chapter 4, the button pressed twice](04-the-button-pressed-twice.md)
