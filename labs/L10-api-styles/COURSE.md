# L10 — API styles (WebFlux, GraphQL, SOAP, Jakarta EE): course

> Read this before EXERCISE.md. Time: about 3 hours of reading and trying the examples.
> Tools: Spring Boot 4.2 (Spring WebFlux 7, Spring for GraphQL 2.1, Spring-WS 5.1), Jakarta EE 11,
> Open Liberty 26.0.0.11, Java 21.

## 1. Why it exists

A bank never has one API style. The mobile app talks REST or GraphQL to a backend-for-frontend; a
statement service streams thousands of lines to a reporting job; the core banking system and the
card processor still speak SOAP with WSDL contracts signed off years ago; and a large part of the
Java estate runs on Jakarta EE application servers (WebSphere, Liberty, JBoss/WildFly), not Spring
Boot. Job postings say "REST/SOAP", "GraphQL", "reactive", "Java EE / Jakarta EE" in the same line.

This lab serves one question, "what is the balance of this account and what moved on it", in four
styles, so you can compare them on the same data and explain the trade-offs in an interview:

| Style | Typical banking use | Strength | Cost |
|---|---|---|---|
| REST on WebFlux | Streaming statements, fan-out to many slow downstream calls | Few threads for many concurrent, I/O-bound requests; streaming | Harder to debug; one blocking call ruins it |
| GraphQL | Customer portal / mobile BFF | The client asks for exactly the fields it shows, in one round trip | Caching, N+1 queries, query cost limits |
| SOAP (WSDL) | Core banking, card and payment networks, B2B | Strict, versioned contract; schema validation; WS-Security | Verbose XML; tooling-heavy |
| JAX-RS on Jakarta EE | Existing application-server estates | Vendor-neutral standard API; runs on any compliant server | You assemble features yourself; fewer conveniences than Boot |

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Reactive Streams | A standard (`Publisher`/`Subscriber`) for asynchronous streams with back-pressure |
| `Mono<T>` / `Flux<T>` | Project Reactor publishers of 0..1 / 0..N items |
| Back-pressure | The consumer tells the producer how many items it can take (`request(n)`) |
| Event loop (Netty) | A few threads that never block and serve many connections; WebFlux's default server |
| NDJSON | Newline-delimited JSON, `application/x-ndjson`: one JSON object per line, ideal for streaming |
| GraphQL schema (SDL) | The typed contract: `type Query`, object types, scalars (`Int`, `String`, `ID`, …) |
| Resolver / data fetcher | The code that returns one field; in Spring, `@QueryMapping` and `@SchemaMapping` methods |
| N+1 problem | One query for N parents, then one more per parent for a child field; fixed with batching (`@BatchMapping`, DataLoader) |
| SOAP envelope | `Envelope` → optional `Header` → `Body` with one payload element (document/literal) |
| WSDL | Describes a SOAP service: types (XSD), messages, port type (operations), binding (SOAP over HTTP), address |
| Contract-first | Write the XSD/WSDL first, generate or hand-write code from it (Spring-WS only supports this) |
| SOAP fault | The error element: `faultcode` (`Client` = your request is wrong, `Server` = we failed) and `faultstring` |
| Jakarta EE | The Eclipse Foundation's continuation of Java EE (`javax.*` → `jakarta.*` since EE 9) |
| JAX-RS / Jakarta REST | The standard Java API for REST resources: `@Path`, `@GET`, `@Produces`, `Application` |
| CDI | Contexts and Dependency Injection: Jakarta's `@Inject`, `@ApplicationScoped` |
| Open Liberty | IBM's open-source Jakarta EE / MicroProfile server; the base of WebSphere Liberty |
| Liberty feature | A unit of server capability (`restfulWS-4.0`) enabled in `server.xml`; only listed features load |

## 3. How it works

```mermaid
flowchart LR
    subgraph data[assets]
      A[(accounts.csv)]
      T[(transactions.csv)]
    end
    subgraph reactive[ReactiveApiApplication :8086, Netty]
      R1[GET /api/v1/accounts/id<br/>Mono]
      R2[GET .../transactions<br/>Flux as NDJSON]
      G[POST /graphql<br/>@QueryMapping / @SchemaMapping]
    end
    subgraph soap[SoapApplication :8087, Tomcat]
      S[POST /ws<br/>MessageDispatcherServlet<br/>PayloadValidatingInterceptor, @Endpoint]
      W[GET /ws/balance.wsdl]
    end
    subgraph liberty[Open Liberty :9086]
      J[GET /ledger/api/accounts/id/balance<br/>JAX-RS resource in ledger.war]
    end
    data --> reactive
    data --> soap
    data --> liberty
```

Why two Spring apps: Spring-WS runs on the Servlet API (it plugs a `MessageDispatcherServlet` into
Tomcat), while WebFlux runs on Netty with no servlets. With both starters on the classpath, Spring
Boot picks the servlet stack unless you say otherwise; each bootstrap class sets its type
explicitly. In real life you would not mix them in one service.

Request life cycle per style:

- **WebFlux**: Netty event-loop thread → `DispatcherHandler` → your method returns a `Flux` at once
  (nothing has run yet) → the framework subscribes and writes each item as it is emitted. Blocking
  inside (JDBC, `Thread.sleep`, `block()`) stalls every connection on that event loop.
- **GraphQL**: one HTTP POST carries a query → graphql-java parses and validates it against the
  schema → calls a data fetcher per field, depth first → the JSON result mirrors the query shape.
  Errors go into `errors[]` with HTTP 200; a missing object is just `null`.
- **SOAP**: POST of an envelope → `MessageDispatcherServlet` → interceptors (validation, security)
  → endpoint chosen by the payload's root element (`@PayloadRoot`) → response payload wrapped in an
  envelope; exceptions turned into faults.
- **JAX-RS on Liberty**: Liberty starts only the features in `server.xml` → deploys `ledger.war` at
  `/ledger` → finds the `Application` subclass and its `@Path` classes → JSON-B writes the record.

## 4. Annotated examples

### 4.1 WebFlux: `Mono` for one, `Flux` for many

```java
@GetMapping("/api/v1/accounts/{id}")
Mono<Summary> account(@PathVariable String id) {
    return Mono.justOrEmpty(store.find(id))                     // Optional -> Mono (empty if absent)
            .map(this::toSummary)
            .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND)));  // empty -> 404
}

@GetMapping(value = "/api/v1/accounts/{id}/transactions", produces = MediaType.APPLICATION_NDJSON_VALUE)
Flux<Line> transactions(@PathVariable String id) {              // NDJSON: written line by line, flushed as emitted
    return Flux.fromIterable(store.lines(id)).map(Line::of);
}
```

A `Flux` returned as `application/json` is collected into one JSON array; as `application/x-ndjson`
or `text/event-stream` it is streamed. With a reactive database driver (R2DBC, reactive MongoDB)
the whole path stays non-blocking; with JDBC you would need `subscribeOn(Schedulers.boundedElastic())`
and you lose most of the benefit.

### 4.2 GraphQL: schema first, then one method per field that needs code

```graphql
type Query { account(id: ID!): Account }
type Account { id: ID! balance: Money! transactions(first: Int = 10, after: ID): [Transaction!]! }
```

```java
@Controller
class AccountGraphQl {
    @QueryMapping                                   // Query.account, argument bound by name
    Mono<Account> account(@Argument String id) { return Mono.justOrEmpty(store.find(id)); }

    @SchemaMapping                                  // Account.balance, parent object injected
    Money balance(Account account) { return store.balanceOf(account.id()); }

    @SchemaMapping                                  // Account.transactions(first, after)
    List<Tx> transactions(Account account, @Argument int first, @Argument String after) { ... }
}
```

Fields with the same name as a record component or getter (`id`, `iban`) need no code. Spring for
GraphQL logs a schema inspection report at start-up listing unmapped fields: read it.

### 4.3 SOAP with Spring-WS: endpoint, fault, validation

```java
@Endpoint
class BalanceEndpoint {
    @PayloadRoot(namespace = "https://ledgerflow.example/ws/balance", localPart = "GetBalanceRequest")
    @ResponsePayload
    GetBalanceResponse getBalance(@RequestPayload GetBalanceRequest request) { ... }   // JAXB classes, or DOM Element
}

@SoapFault(faultCode = FaultCode.CLIENT)            // -> <faultcode>SOAP-ENV:Client</faultcode>
class UnknownAccountException extends RuntimeException { ... }

@Configuration
class WsConfig implements WsConfigurer {            // no @EnableWs in Boot: it disables the auto-configuration
    @Override public void addInterceptors(List<EndpointInterceptor> interceptors) {
        var validator = new PayloadValidatingInterceptor();
        validator.setSchema(new ClassPathResource("ws/balance-types.xsd"));
        validator.setValidateRequest(true);          // a bad request never reaches the endpoint
        validator.setValidateResponse(true);         // and you never send one that breaks your own contract
        // call validator.afterPropertiesSet() when you create it by hand like this
        interceptors.add(validator);
    }
}
```

`application.yml`: `spring.webservices.path: /ws` and `spring.webservices.wsdl-locations: classpath:/ws`
(Boot then serves every `*.wsdl` and `*.xsd` of that folder under `/ws/<file name>`).

### 4.4 JAXB classes from the XSD (optional)

`xjc -d build/generated/xjc -p io.github...soap.gen src/main/resources/ws/balance-types.xsd` (from
`org.glassfish.jaxb:jaxb-xjc`, run from a Gradle `JavaExec` task) generates `GetBalanceRequest`
and `GetBalanceResponse` with `@XmlRootElement`. Add `org.springframework:spring-oxm`,
`jakarta.xml.bind:jakarta.xml.bind-api` and `org.glassfish.jaxb:jaxb-runtime`. Spring-WS then
marshals them for you.

### 4.5 JAX-RS on Open Liberty

```java
@ApplicationPath("/api")                            // everything below /<context-root>/api
public class LedgerApplication extends Application { }

@Path("/accounts/{accountId}/balance")
@ApplicationScoped                                  // CDI: one instance for the application
public class BalanceResource {
    @GET @Produces(MediaType.APPLICATION_JSON)
    public Balance balance(@PathParam("accountId") String id) {
        return store.find(id).orElseThrow(NotFoundException::new);   // -> 404
    }
}
```

```xml
<featureManager>
    <feature>restfulWS-4.0</feature>   <!-- only what you list is loaded -->
    <feature>jsonb-3.0</feature>
    <feature>cdi-4.1</feature>
</featureManager>
<webApplication location="ledger.war" contextRoot="/ledger"/>
```

The WAR contains only your classes: the server provides the API implementations. That is the big
difference with a Spring Boot fat jar, which carries its server and libraries inside.

## 5. Common mistakes

| Mistake | Consequence | Fix |
|---|---|---|
| Blocking call (JDBC, `block()`, `Thread.sleep`) on a WebFlux event loop | Throughput collapses under load; BlockHound reports it | Reactive drivers, or `subscribeOn(boundedElastic())` for the unavoidable blocking call |
| Returning `Flux` as `application/json` and expecting a stream | The whole list is buffered into one array | `produces = APPLICATION_NDJSON_VALUE` (or SSE) |
| WebFlux and MVC starters together without choosing | Boot runs MVC; your `Mono` controllers still work but on Tomcat threads | Pick one per service; set `spring.main.web-application-type` |
| GraphQL errors for "not found" | Clients cannot tell a bug from a missing object | Nullable field returning `null`; errors for real failures |
| GraphQL child field that queries per parent | N+1 queries: 1 + N database calls per request | `@BatchMapping` / DataLoader; also limit query depth and complexity |
| Money as GraphQL `Float` | Rounding errors | Integer minor units (`Int` is 32-bit: use a `Long` scalar or a string for real balances) |
| `@EnableWs` in a Spring Boot app | Spring-WS auto-configuration backs off: no `/ws` servlet, every call 404 | Implement `WsConfigurer` without `@EnableWs` |
| WSDL and XSD with the same file name in `wsdl-locations` | Bean name clash, one of them is not served | Different names (`balance.wsdl`, `balance-types.xsd`) |
| No schema validation on SOAP requests | Garbage reaches business code; error messages leak internals | `PayloadValidatingInterceptor` on requests (and responses in tests) |
| `faultcode Server` for a bad account id | Callers retry a request that can never succeed | `Client` for caller errors, `Server` for yours |
| `javax.ws.rs` imports on a Jakarta EE 9+ server | Classes not found, resource never registered | `jakarta.ws.rs` (the EE 9 namespace change) |
| Packing Jakarta API jars into the WAR | Class-loader conflicts with the server's own implementation | `compileOnly` (Gradle) / `provided` (Maven) |
| Floating image tags (`open-liberty:latest`) | Server version changes under you | Exact tag (`26.0.0.11-full-java21-openj9-ubi-minimal`) |

## 6. Interview questions

1. **When would you choose WebFlux over Spring MVC?** Many concurrent I/O-bound requests (fan-out to slow services, streaming) with a fully non-blocking stack; not for CPU-bound or JDBC-only services, where MVC on virtual threads is simpler.
2. **`Mono` vs `Flux`, and what does "nothing happens until you subscribe" mean?** 0..1 vs 0..N items; the method only builds a pipeline, the framework subscribes when it writes the response.
3. **What is back-pressure?** The subscriber requests n items at a time so a fast producer cannot flood a slow consumer.
4. **REST vs GraphQL for a banking portal?** GraphQL: one round trip, client chooses fields, typed schema, good for many screens; REST: simpler HTTP caching, simpler security per URL, better for public APIs and PSD2-style standards.
5. **What is the N+1 problem in GraphQL and how do you fix it?** A child resolver called once per parent; batch the lookups (`@BatchMapping`/DataLoader) into one call.
6. **How do you secure a GraphQL API against expensive queries?** Max depth and complexity, persisted queries, pagination limits, timeouts, field-level authorization.
7. **Why do banks still use SOAP?** Strict, versioned WSDL/XSD contracts, schema validation, WS-Security (signatures, encryption), mature tooling, long-lived integrations nobody wants to re-certify.
8. **Contract-first vs code-first SOAP?** Contract-first: the XSD/WSDL is the agreement and code follows; code-first leaks Java types into the contract and breaks clients on refactoring. Spring-WS is contract-first only.
9. **Client vs Server SOAP fault?** Client: the request is wrong, do not retry; Server: the provider failed, a retry may work.
10. **Jakarta EE vs Spring Boot?** Jakarta EE is a set of specifications implemented by servers (Liberty, WildFly, Payara); the server provides the runtime and the WAR is thin. Spring Boot embeds the server in the app. Liberty's features and Boot's starters both load only what you ask for.

## 7. Further reading (in this order)

1. Spring WebFlux reference: https://docs.spring.io/spring-framework/reference/web/webflux.html
2. Project Reactor reference ("Which operator do I need?"): https://projectreactor.io/docs/core/release/reference/
3. Spring for GraphQL reference (annotated controllers, `@BatchMapping`): https://docs.spring.io/spring-graphql/reference/
4. GraphQL specification and "Learn" pages: https://graphql.org/learn/
5. Spring Web Services reference: https://docs.spring.io/spring-ws/docs/current/reference/html/
6. Spring Boot reference, "Web Services": https://docs.spring.io/spring-boot/reference/io/webservices.html
7. Jakarta RESTful Web Services 4.0 specification: https://jakarta.ee/specifications/restful-ws/4.0/
8. Open Liberty guides ("Creating a RESTful web service", "Containerizing microservices"): https://openliberty.io/guides/
9. Open Liberty container images: https://openliberty.io/docs/latest/container-images.html
