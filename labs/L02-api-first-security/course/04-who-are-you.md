# Chapter 4: Who are you? Tokens, OAuth 2.0 and Keycloak

> 40 minutes, no Java. This is the theory everybody pretends to know. After it, you will really know it.

## 4.1 Two questions

| Question | Name | Failure |
|---|---|---|
| Who are you? | **Authentication** | 401 |
| Are you allowed to do this? | **Authorization** | 403 |

At a hotel, the reception checks your passport. That is authentication. Then your key card opens room 214 and
not room 215. That is authorization. The door does not know your name and does not care. It checks the card.

Keep the hotel in mind. The whole chapter is that hotel.

(The official name of 401 is "Unauthorized", although it means "not authenticated". It is a historical
mistake, and every developer has been confused by it at least once. Welcome to the club.)

## 4.2 Why not check the password in every service?

Suppose the bank has 40 services, and each one has a login.

- The password travels to 40 places. One weak service leaks it for all of them.
- To add a second factor (a code on your phone), you change 40 services.
- To block an employee who leaves, you change 40 databases, and forget one.

So we build **one** reception. Only the reception sees passwords. Everybody else checks cards.

| The hotel | OAuth 2.0 name | In this lab |
|---|---|---|
| The guest | Resource owner | Céline |
| The reception | Authorization server | **Keycloak** |
| The key card | Access token | A JWT |
| A door | Resource server | **Your Spring API** |
| The app that asks for the card for the guest | Client | `ledgerflow-portal` (Angular) |

**OAuth 2.0** describes how to get and use the key card. **OpenID Connect** (OIDC) adds a small layer that says
*who the guest is*: the ID token. One sentence for the interview: "OAuth 2.0 is about access, OIDC is about
identity."

## 4.3 What is inside the card: the JWT

A JWT looks like random letters, but it is three parts with dots between them:

```
eyJhbGciOiJSUzI1NiJ9 . eyJzdWIiOiJtaWEiLCJleHAiOjE3NjY0MDAwMDB9 . kX3v...
      header                          payload                         signature
```

The first two are ordinary JSON, written in base64url. The payload of a token looks like this:

```json
{
  "iss": "http://localhost:8180/realms/ledgerflow",
  "sub": "4c1f…",
  "exp": 1766400000,
  "preferred_username": "celine",
  "realm_access": { "roles": ["customer"] },
  "customer_id": "CUS-00001"
}
```

| Claim | Meaning | In the hotel |
|---|---|---|
| `iss` (issuer) | Who made this token | Which hotel printed the card |
| `sub` (subject) | The user's unique id | The guest number |
| `exp` (expiry) | When it stops working | Check-out time |
| `realm_access` | Keycloak's place for roles | Guest, cleaner, manager |
| `customer_id` | A claim this lab adds | The room number |

**The most important sentence of this chapter: base64 is not encryption.** Anyone who holds the token can read
it. Never put a password or a secret in a JWT.

Then what stops Céline from changing `customer` to `back-office`? The **signature**.

## 4.4 The signature, without mathematics

Keycloak owns two keys that belong together:

- The **private key** is secret. Only Keycloak has it. It *creates* signatures.
- The **public key** is, well, public. Anybody can download it. It only *checks* signatures.

It is like a wax seal. Only the king has the ring, but everybody can recognise the seal.

The signature is calculated from the header and the payload. Change one letter, and it no longer fits. To make
a new signature, you need the private key, and Céline does not have it.

```mermaid
sequenceDiagram
    participant C as Céline's app
    participant K as Keycloak
    participant A as Your API
    C->>K: login
    K-->>C: token, signed with the PRIVATE key
    C->>A: GET /me/accounts + Authorization: Bearer token
    A->>K: only the first time: your PUBLIC keys, please
    K-->>A: the keys (JWKS)
    A->>A: signature ok? right issuer? not expired?
    A-->>C: 200
    C->>A: next request + token
    A->>A: the keys are in memory: no call to Keycloak
    A-->>C: 200
```

Two consequences, both loved by interviewers:

1. **It is fast.** The API checks a token by itself. It does not ask Keycloak about every request.
2. **You cannot easily take a token back.** Lost your key card at 14:00? It works until it expires. That is why
   access tokens live for minutes. In this lab, for 5 minutes (`accessTokenLifespan: 300`).

### What exactly must be checked?

| Check | If you forget it |
|---|---|
| Signature | Anyone can write their own token |
| `exp` | A stolen token works forever |
| `iss` | A token from *another* Keycloak, where the attacker is the administrator, is accepted |
| The algorithm | The header says `"alg":"none"`, "I have no signature, trust me". Old libraries really did |

One of the exercise's checks sends you exactly such a token with `alg: none`. Spring refuses it by itself, as
long as you let Spring do the work. **Never write your own token verification.**

## 4.5 How a browser gets the token: Authorization Code + PKCE

The Angular app must never see the password. So it sends the user to the reception:

```mermaid
sequenceDiagram
    participant U as Céline
    participant P as Angular app
    participant K as Keycloak
    P->>P: invent a random secret, keep it
    P->>K: send Céline to the login page + a HASH of the secret
    U->>K: types her password (only Keycloak sees it)
    K-->>P: sends her back with a short-lived CODE
    P->>K: the code + the ORIGINAL secret
    K->>K: does the hash of this secret match?
    K-->>P: access token
```

Why a code first, and not the token immediately? Because the way back goes through the browser's address bar,
and addresses end up in the history, in logs, sometimes on a screenshot. A stolen *code* is useless without the
secret that never left the app. That extra secret is **PKCE** (say "pixie").

In this lab you will use a shortcut to get tokens with `curl`, called the *password grant*: you send the user
name and password directly. It is fine in a test with fake users. In a real application it is wrong, because the
app sees the password, which is exactly what we wanted to avoid.

## 4.6 Keycloak in five words

| Word | Meaning | In this lab |
|---|---|---|
| Realm | A separate world with its own users and settings | `ledgerflow` |
| User | A person | `celine`, `alexandre`, `agent` |
| Role | A label for what kind of user it is | `customer`, `back-office` |
| Client | An **application** (not a person!) that may ask for tokens | `ledgerflow-portal` |
| Mapper | A rule that copies something into the token | Adds `customer_id` |

## 4.7 Hold a real token in your hands

In this lab's folder:

```bash
docker compose up -d
```

Wait about a minute, open http://localhost:8180 (admin / admin, local only), and choose the realm
`ledgerflow`. Find Céline, her role, and the attribute `customer_id`. Then, in Git Bash:

```bash
TOKEN=$(curl -s -d "grant_type=password&client_id=ledgerflow-portal&username=celine&password=lab02-password" \
  http://localhost:8180/realms/ledgerflow/protocol/openid-connect/token \
  | sed 's/.*"access_token":"\([^"]*\)".*/\1/')

echo "$TOKEN" | cut -d. -f2 | tr '_-' '/+' | base64 -d 2>/dev/null; echo
```

The second command cuts out the middle part and decodes it. You needed no key and no password to read it. That
is "base64 is not encryption", proven on your own screen. (The last character may be missing. The command is
simple and ignores padding.)

**Now find in your token:** the issuer, the role, and the customer id. Then do the same for `agent`.

<details><summary>What is different for agent?</summary>

The role is `back-office`, and there is **no** `customer_id` at all. An employee is not a customer. Your code
must survive a token without that claim.
</details>

A habit for life: never paste a *real* token into a website that decodes it. While it is valid, that text **is**
the user.

## Say it in your own words

1. 401 or 403: a customer with a valid token opens somebody else's account? (4.1)
2. Céline edits her token and gives herself the role `back-office`. What happens, and why? (4.4)
3. Why does the API not call Keycloak on every request? (4.4)
4. You block a user at 14:00. Why can they still call the API at 14:03? (4.4)
5. What does PKCE protect against? (4.5)

Next: [Chapter 5, what are you allowed to do?](05-what-are-you-allowed-to-do.md)
