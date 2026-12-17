# L16 — Spring AI: natural-language search over transactions: course

> Read this before EXERCISE.md. Time: about 4 hours of reading and trying the examples.
> Tools: Java 21, Spring Boot 4.2, Spring AI 2.1.0 (checked on 2026-12-17), Ollama in Docker
> (`ollama/ollama:0.40.23`, checked on 2026-12-17) with a local model. No paid API key, no account.

## 1. Why it exists

Banks are adding "ask your account" features and internal assistants, and they ask Java developers the same
questions every time: where can the model go wrong, what stops it from moving money, how do you know it works,
and what leaves the bank. A useful pattern that answers all four is **the model chooses filters, the code runs
the query**: the LLM turns "what did I spend on groceries last month?" into
`{category: GROCERIES, fromDate: 2026-11-01, toDate: 2026-11-30}`, and your service runs that against the
account the caller owns. The model never sees other customers' data, never writes, and the result rows come
from your database, not from the model's text.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| LLM, local model | A large language model; here one that runs on your PC through Ollama, so no data leaves it |
| Spring AI | Spring's portable API for chat models, tools, embeddings and vector stores (`ChatClient`, `ChatModel`) |
| `ChatClient` | Fluent API: `prompt().system(..).user(..).tools(..).call().content()` |
| Tool calling (function calling) | The model answers with "call `findTransactions` with these arguments"; Spring AI runs your method and sends the result back |
| Tool schema | The JSON schema of the tool's parameters, generated from the method signature (`@Tool`, `@ToolParam`) |
| Prompt injection | Text in the question (or in data) that tries to override your instructions |
| Guardrail | A check outside the model that refuses or filters (here: refuse write requests before any model call) |
| Eval set | Fixed questions with expected results, scored automatically; the unit test of an LLM feature |
| Temperature | Randomness of the output; 0 for search and extraction |
| RAG | Retrieval-augmented generation: fetch documents, put them in the prompt; this lab retrieves rows through a tool instead |

## 3. How it works

```mermaid
sequenceDiagram
    participant C as Client
    participant S as NaturalLanguageSearch
    participant G as Write guard
    participant M as Local model (Ollama)
    participant T as findTransactions tool
    participant R as TransactionRepository
    C->>S: accountId, question
    S->>G: is this a write request?
    G-->>C: 422 refused (no model call)
    S->>M: system prompt (today's date, rules) + question + tool schema
    M->>T: findTransactions(category, fromDate, ...)  [no accountId]
    T->>R: find(query with the CALLER's accountId, limit 50)
    R-->>T: rows
    T-->>M: rows (JSON)
    M-->>S: short answer
    S-->>C: answer + the rows the tool returned
```

### 3.1 Tools in Spring AI 2.x

Annotate a method with `@Tool` (and its parameters with `@ToolParam`) on an object you pass to
`.tools(object)`. Spring AI builds the JSON schema from the parameter types (records, enums and `LocalDate` work),
sends it with the prompt, and when the model asks for a call, converts the arguments, runs your method and sends
the return value back, in a loop until the model answers in text. The tool object is created per request, so it
can hold the caller's account and collect the rows it returned.

### 3.2 Security: the model is an untrusted user

Treat everything the model produces like user input. Three rules, in order of importance:

1. **Capability**: only expose what the feature needs. One read-only tool, no `accountId` parameter: the
   account is bound in code. Even a fully hijacked model can only read the caller's own transactions.
2. **Refuse early**: requests to move money or change data are refused before the model is called (cheaper,
   deterministic, testable). A keyword list is a start, not an answer: "show the transfers I received" must
   still work, and attackers rephrase. Check behaviour, not words, where you can.
3. **Ground the output**: return the rows the tool returned, not numbers the model typed. Models miscount and
   invent; your repository does not.

### 3.3 Evaluating an LLM feature

Unit tests with a **scripted stub model** check your code (tool registered, guard, account binding). They say
nothing about whether the model picks the right filters. An **eval set** does: fixed questions with expected
results, run against the real model, scored, with a threshold (this lab: 80 %). Run it when you change the
model, the prompt or the tool description, and keep the results file in git so changes are visible.

## 4. Annotated examples

### 4.1 A ChatClient call with a per-request tool object

```java
var tools = new AccountTools(accountId);                         // bound to the caller, collects rows
String answer = chatClient.prompt()
        .system("You search one customer's transactions. Today is " + LocalDate.now(clock) + ". ...")
        .user(question)
        .tools(tools)                                            // schema from the @Tool method
        .call()
        .content();
return new SearchResult(answer, tools.rows(), false);
```

### 4.2 A tool method

```java
@Tool(name = "findTransactions", description = "Find the customer's transactions. All filters are optional.")
List<Transaction> findTransactions(
        @ToolParam(required = false, description = "first booking date, ISO, inclusive") LocalDate fromDate,
        @ToolParam(required = false) Transaction.Category category /* ... */) {
    return repository.find(new TransactionQuery(accountId, fromDate, /* ... */), TransactionRepository.MAX_LIMIT);
}
```

### 4.3 A stub model for unit tests

```java
class ScriptedChatModel implements ChatModel {
    public ChatResponse call(Prompt prompt) {
        var tools = ((ToolCallingChatOptions) prompt.getOptions()).getToolCallbacks();   // what you offered
        String rows = tools.getFirst().call("{\"category\":\"RENT\"}");                    // as a model would
        return new ChatResponse(List.of(new Generation(new AssistantMessage("Here they are."))));
    }
    public ChatOptions getOptions() { return ToolCallingChatOptions.builder().build(); }
}
```

## 5. Common mistakes

| Mistake | Consequence | Fix |
|---|---|---|
| `accountId` as a tool parameter | Prompt injection reads another customer's data | Bind the account in code |
| A generic `runSql` or `httpGet` tool | The model can do anything the tool can | Narrow, typed, read-only tools |
| Returning the model's text as the data | Invented or miscounted amounts | Return the tool's rows |
| No "today" in the prompt | "Last month" resolves to the model's training date | Inject the date from a `Clock` |
| Testing only with the real model | Slow, flaky, needs a GPU in CI | Stub model for code, eval set for quality |
| Sending customer data to a hosted model without approval | Data protection and bank policy breach | Local model, or an approved provider with a data agreement |
| Temperature 0.7 for extraction | Different filters for the same question | Temperature 0 |
| Unbounded results | Huge prompts, slow, costly | A limit in the repository (50 here) |

## 6. Interview questions

1. **How do you stop an LLM feature from moving money?** It has no tool that can; write requests are refused in code before the model call; tested with a stub model.
2. **What is prompt injection, and how did you limit its impact?** Instructions hidden in input; the account is bound in code, so even a hijacked model only reads the caller's data.
3. **How do you test an LLM feature?** Unit tests with a scripted model for the code paths; an eval set against the real model with a threshold, versioned results.
4. **Tool calling vs RAG?** Tools fetch exact, structured data through your code; RAG retrieves text by similarity for the model to read.
5. **Why a local model here?** No data leaves the machine, no key, no cost; the trade-off is quality and speed.
6. **What would you log, and what not?** Questions, tool arguments, latency, refusals; no full customer data in prompts logs without masking.
7. **How do you choose and upgrade the model?** Run the eval set on each candidate; keep the threshold; watch latency and licence.

## 7. Further reading (in this order)

1. Spring AI reference, ChatClient and Tool Calling: https://docs.spring.io/spring-ai/reference/api/chatclient.html and https://docs.spring.io/spring-ai/reference/api/tools.html
2. Spring AI reference, Ollama chat: https://docs.spring.io/spring-ai/reference/api/chat/ollama-chat.html
3. Ollama Docker image: https://hub.docker.com/r/ollama/ollama
4. OWASP Top 10 for LLM Applications (prompt injection, excessive agency): https://genai.owasp.org/llm-top-10/
5. Spring AI reference, Evaluation testing: https://docs.spring.io/spring-ai/reference/api/testing.html
