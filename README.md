# native-test-app

Spring Boot POC that exercises Spring Data Redis (Lettuce) end-to-end on the
JVM **and** as a GraalVM native image — without `reactor-core` on the
classpath.

It depends on JitPack-published forks of SDR and Lettuce in which Project
Reactor is made optional (the *reactor-optional* refactor):

| Coordinate | Source |
|---|---|
| `com.github.a-TODO-rov:spring-data-redis:reactor-optional-native-SNAPSHOT` | branch `reactor-optional-native` |
| `com.github.a-TODO-rov:lettuce:reactor-optional-native-SNAPSHOT`           | branch `reactor-optional-native` |

Successful execution (26/26 scenarios, no `reactor-core` on the classpath) is
the proof point.

## Prerequisites

- **GraalVM 25** (used for both JVM compile and native image; Maven also runs
  on this JDK). Verify: `java -version` reports `Oracle GraalVM 25.x`.
- **Maven** 3.9+
- **Docker** (for the Redis fixtures used by the scenarios)
- Internet access on first build (JitPack fetches the dependency jars)

## Required Redis topology

The scenarios connect to several local Redis endpoints:

| Endpoint           | Port(s)               | Used by                                                  |
|--------------------|-----------------------|----------------------------------------------------------|
| Standalone         | `16379`               | most scenarios (default `RedisConnectionFactory`)        |
| Cluster (3 nodes)  | `36379`, `36380`, `36381` | `testClusterConnection`                              |
| Sentinel           | `26381` (master `mymaster`) | `testSentinelConnection`                            |
| Standalone (auth)  | `6484` (no auth at start)   | `testPasswordAuthentication`, `testAclAuthentication` |

A working compose file lives in the sibling Lettuce checkout:

```bash
cd ../lettuce/src/test/resources/docker-env
docker compose up -d
```

(Or stand up your own Redis instances on the same ports.)

## Build & run on the JVM

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/graalvm-25.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"

mvn -DskipTests package
java -jar target/native-test-app-0.0.1-SNAPSHOT.jar
```

Expected tail:

```
>>> RESULT: 26 passed, 0 failed
```

## Build & run as a native image

```bash
mvn -Pnative -DskipTests native:compile
./target/native-test-app
```

Build takes ~1–2 minutes (peak ~6 GB RSS); the resulting binary starts in
~70 ms and prints the same `>>> RESULT: 26 passed, 0 failed`.

## What the scenarios cover

`ScenarioRunner` runs 26 scenarios in a fixed order:

> string / hash / list / set / zset / geo / hyperloglog / pipeline / scripting
> / bound ops / streams / atomic long / list wrapper / **caching** / pubsub /
> **repository** (`@RedisHash`) / **cluster** / **sentinel** / **password
> auth** / **transaction (MULTI/EXEC)** / **pattern pubsub (PSUBSCRIBE)** /
> **SCAN cursor** / **RedisCallback (low-level)** / **TTL/persist** /
> **bitmap ops** / **ACL username+password auth**

Each prints `[ OK ]` or `[FAIL]`, finishing with the result line above.

## Project layout

```
src/main/java/com/example/app/
  NativeTestApp.java     // Spring Boot entry point, beans, listener container
  ScenarioRunner.java    // 26 scenarios, runs at startup via ApplicationRunner
  GreetingService.java   // @Cacheable demo for the cache scenario
  Person.java            // @RedisHash entity for the repository scenario
  PersonRepository.java
  MyListener.java        // pub/sub MessageListener
src/main/resources/
  application.properties // disables web stack & banner
```

## Notes

- The app is non-web (`spring.main.web-application-type=none`).
- No reactor on the classpath: any reachability of `reactor.core.*` from
  Spring Data Redis or Lettuce will fail at native image build time. A green
  run confirms the *reactor-optional* contract.
- First Maven build downloads JitPack-built jars (~5 MB total) and may take
  ~30 s of network time; subsequent builds are cached locally.

