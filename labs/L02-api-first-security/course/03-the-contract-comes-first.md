# Chapter 3: The contract comes first

> 35 minutes. Keep `openapi/accounts.yaml` open: you will need to read it fluently for the exercise.

The café grows. One person builds the mobile app, another the website. On Tuesday you rename `price` to
`unitPrice`, because it is a better name. Your code compiles. Your tests are green. The app shows
"Latte: undefined".

Nobody did anything stupid. There was simply no place where the agreement was written down.

## 3.1 Code-first or API-first?

| | Code-first | API-first |
|---|---|---|
| You start with | Java classes | A text file that describes the API |
| The documentation | Is produced from the code afterwards | *Is* the starting point |
| The mobile team starts | When your server works | Today, with a fake server made from the file |
| You rename a field | It leaks out, silently | The build or a test stops you |

API-first means: agree on the file, then everybody builds their side. Like two teams digging a tunnel from
both sides of a mountain, it helps to agree on where the middle is.

The file's format is **OpenAPI**.

## 3.2 Reading an OpenAPI file

Here is one café endpoint. Read it from top to bottom like a story:

```yaml
openapi: 3.1.0
info: { title: Café API, version: 1.0.0 }
paths:
  /api/v1/drinks/{id}:                 # this address...
    get:                               # ...with GET
      tags: [Drinks]                   # group: becomes the name of the Java interface
      operationId: getDrink            # becomes the name of the Java method
      summary: One drink from the menu
      parameters:
        - name: id
          in: path                     # path, query or header
          required: true
          schema: { type: integer, format: int64, minimum: 1 }
      responses:
        "200":                         # if it works, you get...
          description: The drink
          content:
            application/json:
              schema: { $ref: "#/components/schemas/Drink" }
        "404":
          description: Not on the menu
components:
  schemas:
    Drink:                             # the shape, defined once
      type: object
      additionalProperties: false      # no surprise fields
      required: [id, name, price]
      properties:
        id: { type: integer, format: int64 }
        name: { type: string, maxLength: 40 }
        price: { type: number }
```

Three things deserve a second look:

- **`$ref`** is a link: "the shape is described over there". It avoids copying the same definition ten times.
- **`required`** is a list of names, next to `properties`, not inside each one. A property missing from this
  list is *optional*, and clients must be ready to live without it.
- **`additionalProperties: false`** means that one extra field breaks the contract. It is strict, and it is how
  you find out that you are leaking `supplierCost`.

**Exercise for your eyes:** open `openapi/accounts.yaml` and answer from the file only.

1. What is the largest allowed `size` of a page?
2. Which field tells you how many accounts exist in total?
3. Which errors promise a problem body, and which promise only a status?

<details><summary>Answers</summary>

1. 100.
2. `totalElements`, in `AccountPage`.
3. 400 and 404 promise `application/problem+json`. 401 and 403 promise only the status.
</details>

## 3.3 Let a machine write the boring part

The **OpenAPI Generator** reads the file and writes Java. From the YAML above it produces this (we removed the
documentation annotations):

```java
@Validated
public interface DrinksApi {

    @RequestMapping(method = RequestMethod.GET, value = "/api/v1/drinks/{id}",
                    produces = { "application/json" })
    @Valid ResponseEntity<Drink> getDrink(@Min(value = 1L) @PathVariable("id") Long id);
}
```

Compare it with the YAML, piece by piece. `tags` became the interface name. `operationId` became the method
name. `minimum: 1` became `@Min(1)`. The class `Drink` was generated too.

Your controller only fills in the body:

```java
@RestController
class DrinksController implements DrinksApi {

    @Override
    public ResponseEntity<Drink> getDrink(Long id) {      // no @GetMapping: the interface has it
        …
    }
}
```

Change the path in the YAML, and the server's path changes with it. Rename the operation, and your class **no
longer compiles**. That is wonderful: the mistake appears on your screen in two seconds, and not in the mobile
app on Tuesday.

**Did you notice `@Validated` on the interface?** That is trap 2 from chapter 2. Go back to that table if you
do not remember what it does to a bad `size`. You will meet it in the exercise.

## 3.4 Generated code in a Gradle build

```kotlin
plugins {
    id("org.openapi.generator") version "7.28.0"
}

openApiGenerate {
    generatorName = "spring"
    inputSpec = layout.projectDirectory.file("openapi/drinks.yaml")
    outputDir = layout.buildDirectory.dir("generated/openapi")
    apiPackage = "cafe.api"                 // where DrinksApi goes
    modelPackage = "cafe.api.model"         // where Drink goes
    configOptions = mapOf(
        "interfaceOnly" to "true",          // only the interface: the controller is yours
        "useTags" to "true",                // tag "Drinks" -> DrinksApi
        "useSpringBoot3" to "true",         // modern imports (jakarta.*), right for Boot 4 too
        "openApiNullable" to "false",       // one library less
        "skipDefaultInterface" to "true"    // no default bodies: forget a method and it won't compile
    )
}

sourceSets { main { java.srcDir(layout.buildDirectory.dir("generated/openapi/src/main/java")) } }
tasks.compileJava { dependsOn(tasks.openApiGenerate) }
```

The last two lines are the ones people forget:

1. `srcDir`: "there is more source code in this folder". Without it, Java cannot find `DrinksApi`.
2. `dependsOn`: "generate **before** you compile". Without it, the first build on a clean machine fails, and
   the second one works. That is a nice way to lose an afternoon.

The generated code lives in `build/`, which git ignores. It is *output*, like a compiled class. **Never edit
it**: the next build deletes your change without a word. If it is wrong, the YAML is wrong.

**Expect compile errors the first time.** The generated code uses annotations from a library your project may
not have yet, `io.swagger.core.v3:swagger-annotations-jakarta`. Read the first line of the error,
`package ... does not exist`, search for that package on Maven Central, and add the library with an exact
version. Being able to do this calmly is a skill in itself.

## 3.5 Contract tests: trust, but verify

The generator makes the method signatures agree. It cannot check the **values** you return. Your code can still
send `null` for a required field, or an account type that is not in the list.

A contract test takes a real response and compares it with the file:

```java
var contract = OpenApiInteractionValidator.createForSpecificationUrl("openapi/drinks.yaml").build();

var response = SimpleResponse.Builder.status(200)
        .withContentType("application/json")
        .withBody("""
                {"id": 1, "name": "Latte", "price": 3.80, "supplierCost": 0.40}
                """)
        .build();

var report = contract.validateResponse("/api/v1/drinks/1", Request.Method.GET, response);
assertThat(report.getMessages()).isEmpty();      // fails: supplierCost is not in the contract
```

| Test | The question it answers |
|---|---|
| Unit | Is my logic right? |
| Integration | Do the parts work together? |
| **Contract** | Is this message what we *promised*? |

A response can be perfectly logical and still break the promise. That is why this test exists.

## 3.6 Changing a contract without breaking anyone

| Change | Does it break old clients? |
|---|---|
| Add a new endpoint | No |
| Add an optional request field | No |
| Add a field to a response | Usually no, if clients ignore what they do not know |
| Rename or remove a field | **Yes** |
| Make an optional request field required | **Yes** |
| Add a new value to an `enum` in a response | **Often yes**. A client with a `switch` and no default can fail |

For the bold ones, publish `/api/v2` next to v1, tell everybody the date when v1 ends, and only then remove it.

## Say it in your own words

1. What can the mobile team do on day one with API-first? (3.1)
2. Where does the name `getDrink` come from? (3.3)
3. The generated class has a mistake. Where do you fix it? (3.4)
4. What can a contract test find that the compiler cannot? (3.5)

You can now do **steps 1 and 2** of [EXERCISE.md](../EXERCISE.md). First delete your `cafe` package.

Next: [Chapter 4, who are you?](04-who-are-you.md)
