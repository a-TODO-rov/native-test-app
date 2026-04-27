# native-test-app

Spring Boot POC that exercises Spring Data Redis (Lettuce) end-to-end on the
JVM **and** as a GraalVM native image — without `reactor-core` on the
classpath.

It depends on JitPack-published forks of SDR and Lettuce in which Project
Reactor is made optional (the *reactor-optional* refactor). The actual changes
are tracked in two PRs — read them to see exactly what was decoupled and
why:

| Fork | Maven coordinate | Branch | Pull request                                                                                                                                            |
|---|---|---|---------------------------------------------------------------------------------------------------------------------------------------------------------|
| Spring Data Redis (the POC's main subject) | `com.github.a-TODO-rov:spring-data-redis:reactor-optional-native-SNAPSHOT` | `reactor-optional-native` | **[a-TODO-rov/spring-data-redis#1 — Reactor optional changes in SDR](https://github.com/a-TODO-rov/spring-data-redis/pull/2)** *(+303 / −57, 18 files)* |
| Lettuce (consumed transitively by SDR's Lettuce connector) | `com.github.a-TODO-rov:lettuce:reactor-optional-native-SNAPSHOT` | `reactor-optional-native` | **[a-TODO-rov/lettuce#2 — Reactor optional changes in Lettuce](https://github.com/a-TODO-rov/lettuce/pull/2)** *(+2475 / −648, 83 files)*               |

Successful execution (26/26 scenarios, no `reactor-core` on the classpath) is
the proof point that the changes in those PRs do not regress the imperative
API surface that Spring Data Redis exposes.

## Prerequisites

The source level is Java 17, so JVM mode runs on any vendor's JDK 17+.
The native image build requires GraalVM 25 (Spring Boot 4 / Spring Framework 7
baseline).

| Goal                          | JDK required                                         |
|-------------------------------|------------------------------------------------------|
| Inspect dependency tree only  | any JDK 17+                                          |
| Build & run on the JVM        | any JDK 17+ (Temurin, Zulu, Corretto, GraalVM, …)    |
| Build & run as a native image | **GraalVM 25** (provides `native-image`)             |

Also required:

- **Maven** 3.9+
- **Docker** (for the Redis fixtures used by the scenarios)
- Internet access on first build (JitPack fetches the dependency jars)

## Verify no Reactor on the classpath

Before running anything, you can confirm the *reactor-optional* contract holds
purely by inspecting the resolved dependency graph (no Redis or Docker needed):

```bash
mvn dependency:tree | grep -iE ":reactor-|reactor-core|reactor-pool|spring-data-redis|lettuce"
```

Expected output (exactly two lines, both forks, zero `reactor-*` artifacts):

```
[INFO] +- com.github.a-TODO-rov:spring-data-redis:jar:reactor-optional-native-SNAPSHOT:compile
[INFO] \- com.github.a-TODO-rov:lettuce:jar:reactor-optional-native-SNAPSHOT:compile
```

Any `io.projectreactor:reactor-core` or `io.projectreactor:reactor-pool` line
in the output means the contract is broken and the native build will pull
Reactor classes into the image.

## Required Redis topology

The scenarios in `ScenarioRunner` deliberately exercise four different ways an
application can talk to Redis through Spring Data Redis: **standalone**,
**cluster**, **sentinel**, and an **auth-enabled standalone** (used for both
classic `requirepass` and ACL `username+password`). Each one has to be
reachable on a fixed host port at startup, otherwise the corresponding
scenario fails (the others continue).

| Topology              | Host port(s)                 | Hard-coded in `ScenarioRunner`                         | Scenarios that need it                                              |
|-----------------------|------------------------------|--------------------------------------------------------|---------------------------------------------------------------------|
| Standalone (default)  | `16379`                      | injected `RedisConnectionFactory` (auto-config default) | All 22 "general" scenarios (strings/hash/list/…/streams/repository/…) |
| Cluster (3 nodes)     | `36379`, `36380`, `36381`    | `RedisClusterConfiguration` with three `clusterNode(…)` | `testClusterConnection`                                             |
| Sentinel              | `26381` (master `mymaster`)  | `RedisSentinelConfiguration().master("mymaster").sentinel("localhost", 26381)` | `testSentinelConnection`                                            |
| Standalone (auth)     | `6484` (no auth at start)    | `RedisStandaloneConfiguration("localhost", 6484)`       | `testPasswordAuthentication`, `testAclAuthentication`               |

The auth scenario flips `requirepass` on at the start, runs its assertions,
then unsets it again — so the same instance can be reused across runs without
manual cleanup. The ACL scenario creates `scntestuser` via `ACL SETUSER` and
deletes it at the end.

### Spinning Redis up with Docker

The Lettuce fork ships a ready-made compose file that already exposes all four
of these endpoints (it provisions a much larger superset for Lettuce's own
test matrix — TLS variants, toxiproxy, multi-DB failover — but those are
unused here):

> [`a-TODO-rov/lettuce` → `src/test/resources/docker-env/docker-compose.yml`](https://github.com/a-TODO-rov/lettuce/blob/main/src/test/resources/docker-env/docker-compose.yml)

The relevant services in that file are:

| Service                 | Container port → host port      | Provides                                  |
|-------------------------|----------------------------------|-------------------------------------------|
| `standalone-stack`      | `6379` → **`16379`**             | The default standalone instance           |
| `clustered-stack`       | `36379-36381` → **`36379-36381`** | The 3-node cluster                        |
| `redis-standalone-4`    | **`6484`** and **`26381`**       | The auth instance + the sentinel endpoint |

If you have the Lettuce fork checked out as a sibling directory, the fastest
way to bring everything up is:

```bash
git clone https://github.com/a-TODO-rov/lettuce.git ../lettuce
cd ../lettuce/src/test/resources/docker-env
export REDIS_ENV_WORK_DIR=$(pwd)/work       # required by the compose file
docker compose up -d standalone-stack clustered-stack redis-standalone-4
```

(Omit the explicit service list to bring up the entire matrix; the POC will
ignore the extra containers.)

Don't want Docker? Run any equivalent local Redis instances on the same four
sets of ports — `ScenarioRunner` only cares about the host:port pairs above,
not how they were started.

## Build & run on the JVM

Any JDK 17+ works. Example with Zulu 17:

```bash
export JAVA_HOME=/path/to/zulu-17        # or Temurin 17, Corretto 17, GraalVM 25, …
export PATH="$JAVA_HOME/bin:$PATH"

mvn -DskipTests package
java -jar target/native-test-app-0.0.1-SNAPSHOT.jar
```

Expected tail:

```
>>> RESULT: 26 passed, 0 failed
```

## Build & run as a native image

GraalVM 25 is required here:

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/graalvm-25.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"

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

