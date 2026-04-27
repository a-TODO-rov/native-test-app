package com.example.app;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.springframework.boot.ApplicationRunner;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisClusterConfiguration;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisSentinelConfiguration;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.BoundValueOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.data.redis.support.atomic.RedisAtomicLong;
import org.springframework.data.redis.support.collections.RedisList;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.stereotype.Component;

@Component
public class ScenarioRunner implements ApplicationRunner {

	private final StringRedisTemplate strings;
	private final RedisTemplate<String, Object> template;
	private final RedisConnectionFactory cf;
	private final GreetingService greeter;
	private final MyListener listener;
	private final RedisMessageListenerContainer listenerContainer;
	private final PersonRepository people;

	public ScenarioRunner(StringRedisTemplate strings, RedisTemplate<String, Object> template,
			RedisConnectionFactory cf, GreetingService greeter, MyListener listener,
			RedisMessageListenerContainer listenerContainer, PersonRepository people) {
		this.strings = strings;
		this.template = template;
		this.cf = cf;
		this.greeter = greeter;
		this.listener = listener;
		this.listenerContainer = listenerContainer;
		this.people = people;
	}

	@Override
	public void run(org.springframework.boot.ApplicationArguments args) {
		int pass = 0, fail = 0;
		for (Runnable scenario : scenarios()) {
			String name = scenario.getClass().getSimpleName();
			try {
				scenario.run();
				System.out.println("[ OK ] " + name);
				pass++;
			} catch (Throwable t) {
				System.out.println("[FAIL] " + name + " : " + t);
				t.printStackTrace(System.out);
				fail++;
			}
		}
		System.out.println(">>> RESULT: " + pass + " passed, " + fail + " failed");
	}

	private Runnable[] scenarios() {
		return new Runnable[] {
				this::testStringOps,
				this::testHashOps,
				this::testListOps,
				this::testSetOps,
				this::testZSetOps,
				this::testGeoOps,
				this::testHyperLogLogOps,
				this::testPipeline,
				this::testScripting,
				this::testBoundOps,
				this::testStreamOps,
				this::testRedisAtomicLong,
				this::testRedisListWrapper,
				this::testCaching,
				this::testPubSub,
				this::testRepository,
				this::testClusterConnection,
				this::testSentinelConnection,
				this::testPasswordAuthentication,
				this::testTransaction,
				this::testPatternPubSub,
				this::testScanCursor,
				this::testRedisCallback,
				this::testExpirationTtl,
				this::testBitmapOps,
				this::testAclAuthentication,
		};
	}

	void testStringOps() {
		strings.opsForValue().set("scn:str", "hello");
		if (!"hello".equals(strings.opsForValue().get("scn:str"))) throw new AssertionError();
	}

	void testHashOps() {
		template.opsForHash().put("scn:hash", "f1", "v1");
		if (!"v1".equals(template.opsForHash().get("scn:hash", "f1"))) throw new AssertionError();
	}

	void testListOps() {
		template.delete("scn:list");
		template.opsForList().rightPush("scn:list", "a");
		template.opsForList().rightPush("scn:list", "b");
		if (template.opsForList().size("scn:list") != 2) throw new AssertionError();
	}

	void testSetOps() {
		template.delete("scn:set");
		template.opsForSet().add("scn:set", "x", "y", "z");
		if (template.opsForSet().size("scn:set") != 3) throw new AssertionError();
	}

	void testZSetOps() {
		template.delete("scn:zset");
		template.opsForZSet().add("scn:zset", "one", 1.0);
		template.opsForZSet().add("scn:zset", "two", 2.0);
		if (template.opsForZSet().size("scn:zset") != 2) throw new AssertionError();
	}

	void testGeoOps() {
		template.delete("scn:geo");
		template.opsForGeo().add("scn:geo", new Point(13.361389, 38.115556), "Palermo");
		template.opsForGeo().add("scn:geo", new Point(15.087269, 37.502669), "Catania");
		if (template.opsForGeo().distance("scn:geo", "Palermo", "Catania") == null) throw new AssertionError();
	}

	void testHyperLogLogOps() {
		template.delete("scn:hll");
		template.opsForHyperLogLog().add("scn:hll", "a", "b", "c", "a");
		if (template.opsForHyperLogLog().size("scn:hll") < 2) throw new AssertionError();
	}

	void testPipeline() {
		List<Object> results = strings.executePipelined((org.springframework.data.redis.core.RedisCallback<Object>) conn -> {
			conn.stringCommands().set("scn:pipe:1".getBytes(), "a".getBytes());
			conn.stringCommands().set("scn:pipe:2".getBytes(), "b".getBytes());
			return null;
		});
		if (results.size() != 2) throw new AssertionError("pipeline size=" + results.size());
	}

	void testScripting() {
		DefaultRedisScript<Long> script = new DefaultRedisScript<>("return 42", Long.class);
		Long result = strings.execute(script, Collections.emptyList());
		if (result == null || result != 42L) throw new AssertionError("script=" + result);
	}

	void testBoundOps() {
		BoundValueOperations<String, String> bound = strings.boundValueOps("scn:bound");
		bound.set("bv");
		if (!"bv".equals(bound.get())) throw new AssertionError();
	}

	void testStreamOps() {
		template.delete("scn:stream");
		template.opsForStream().add(MapRecord.create("scn:stream", Collections.singletonMap("k", "v")));
		List<MapRecord<String, Object, Object>> records = template.opsForStream().read(
				StreamReadOptions.empty().count(10),
				StreamOffset.fromStart("scn:stream"));
		if (records == null || records.isEmpty()) throw new AssertionError("stream empty");
	}

	void testRedisAtomicLong() {
		RedisAtomicLong counter = new RedisAtomicLong("scn:counter", cf, 0L);
		counter.incrementAndGet();
		counter.incrementAndGet();
		if (counter.get() != 2L) throw new AssertionError("counter=" + counter.get());
	}

	void testRedisListWrapper() {
		strings.delete("scn:rlist");
		RedisList<String> list = RedisList.create("scn:rlist", strings);
		list.addAll(Arrays.asList("p", "q", "r"));
		if (list.size() != 3) throw new AssertionError();
	}

	void testCaching() {
		strings.delete("greetings::alice");
		String a = greeter.greet("alice");
		String b = greeter.greet("alice");
		if (!a.equals(b)) throw new AssertionError();
		if (greeter.getCallCount() != 1) throw new AssertionError("calls=" + greeter.getCallCount());
	}

	void testPubSub() {
		try {
			listenerContainer.start();
			Thread.sleep(200);
			strings.convertAndSend("native-test:channel", "ping");
			if (!listener.getLatch().await(3, TimeUnit.SECONDS)) throw new AssertionError("no message");
			if (!"ping".equals(listener.getLastMessage())) throw new AssertionError();
		} catch (Exception ie) {
			Thread.currentThread().interrupt();
			throw new AssertionError(ie);
		}
	}

	void testRepository() {
		people.deleteAll();
		people.save(new Person("p1", "Alice", "Smith"));
		people.save(new Person("p2", "Bob", "Jones"));
		List<Person> alices = people.findByFirstname("Alice");
		if (alices.size() != 1 || !"p1".equals(alices.get(0).getId())) throw new AssertionError("alices=" + alices);
		if (people.count() != 2) throw new AssertionError("count=" + people.count());
	}

	void testClusterConnection() {
		RedisClusterConfiguration cfg = new RedisClusterConfiguration();
		cfg.clusterNode("localhost", 36379);
		cfg.clusterNode("localhost", 36380);
		cfg.clusterNode("localhost", 36381);
		LettuceConnectionFactory clusterCf = new LettuceConnectionFactory(cfg);
		clusterCf.afterPropertiesSet();
		try {
			org.springframework.data.redis.core.StringRedisTemplate t = new org.springframework.data.redis.core.StringRedisTemplate(clusterCf);
			t.opsForValue().set("scn:cluster:key", "cv");
			if (!"cv".equals(t.opsForValue().get("scn:cluster:key"))) throw new AssertionError();
		} finally {
			clusterCf.destroy();
		}
	}

	void testSentinelConnection() {
		RedisSentinelConfiguration cfg = new RedisSentinelConfiguration()
				.master("mymaster")
				.sentinel("localhost", 26381);
		LettuceConnectionFactory sentinelCf = new LettuceConnectionFactory(cfg);
		sentinelCf.afterPropertiesSet();
		try {
			org.springframework.data.redis.core.StringRedisTemplate t = new org.springframework.data.redis.core.StringRedisTemplate(sentinelCf);
			t.opsForValue().set("scn:sentinel:key", "sv");
			if (!"sv".equals(t.opsForValue().get("scn:sentinel:key"))) throw new AssertionError();
		} finally {
			sentinelCf.destroy();
		}
	}

	void testPasswordAuthentication() {
		final String pwd = "scnpass";
		RedisStandaloneConfiguration unauth = new RedisStandaloneConfiguration("localhost", 6484);
		LettuceConnectionFactory adminCf = new LettuceConnectionFactory(unauth);
		adminCf.afterPropertiesSet();
		try (RedisConnection c = adminCf.getConnection()) {
			c.serverCommands().setConfig("requirepass", pwd);
		} finally {
			adminCf.destroy();
		}
		RedisStandaloneConfiguration authed = new RedisStandaloneConfiguration("localhost", 6484);
		authed.setPassword(RedisPassword.of(pwd));
		LettuceConnectionFactory cf = new LettuceConnectionFactory(authed);
		cf.afterPropertiesSet();
		try {
			org.springframework.data.redis.core.StringRedisTemplate t = new org.springframework.data.redis.core.StringRedisTemplate(cf);
			t.opsForValue().set("scn:auth:key", "av");
			if (!"av".equals(t.opsForValue().get("scn:auth:key"))) throw new AssertionError();
			try (RedisConnection c = cf.getConnection()) {
				c.serverCommands().setConfig("requirepass", "");
			}
		} finally {
			cf.destroy();
		}
	}

	void testTransaction() {
		strings.delete("scn:tx:k1");
		strings.delete("scn:tx:k2");
		List<Object> results = strings.execute(new SessionCallback<List<Object>>() {
			@Override
			@SuppressWarnings("unchecked")
			public List<Object> execute(org.springframework.data.redis.core.RedisOperations operations) {
				operations.multi();
				operations.opsForValue().set("scn:tx:k1", "v1");
				operations.opsForValue().set("scn:tx:k2", "v2");
				return operations.exec();
			}
		});
		if (results == null || results.size() != 2) throw new AssertionError("tx results=" + results);
		if (!"v1".equals(strings.opsForValue().get("scn:tx:k1"))) throw new AssertionError();
		if (!"v2".equals(strings.opsForValue().get("scn:tx:k2"))) throw new AssertionError();
	}

	void testPatternPubSub() {
		try {
			java.util.concurrent.CountDownLatch patternLatch = new java.util.concurrent.CountDownLatch(1);
			java.util.concurrent.atomic.AtomicReference<String> received = new java.util.concurrent.atomic.AtomicReference<>();
			RedisMessageListenerContainer container = new RedisMessageListenerContainer();
			container.setConnectionFactory(cf);
			container.addMessageListener((message, pattern) -> {
				received.set(new String(message.getBody()));
				patternLatch.countDown();
			}, new PatternTopic("scn:pattern:*"));
			container.afterPropertiesSet();
			container.start();
			Thread.sleep(300);
			strings.convertAndSend("scn:pattern:chan1", "pmsg");
			if (!patternLatch.await(3, TimeUnit.SECONDS)) throw new AssertionError("no pattern message");
			if (!"pmsg".equals(received.get())) throw new AssertionError("got=" + received.get());
			container.stop();
			container.destroy();
		} catch (Exception ie) {
			Thread.currentThread().interrupt();
			throw new AssertionError(ie);
		}
	}

	void testScanCursor() {
		for (int i = 0; i < 20; i++) {
			strings.opsForValue().set("scn:scan:" + i, "val" + i);
		}
		int count = 0;
		try (Cursor<String> cursor = strings.scan(ScanOptions.scanOptions().match("scn:scan:*").count(5).build())) {
			while (cursor.hasNext()) {
				cursor.next();
				count++;
			}
		}
		if (count < 20) throw new AssertionError("scan count=" + count);
		// Also test HSCAN
		for (int i = 0; i < 10; i++) {
			template.opsForHash().put("scn:hscan", "field" + i, "hv" + i);
		}
		int hcount = 0;
		try (Cursor<java.util.Map.Entry<Object, Object>> hcursor = template.opsForHash()
				.scan("scn:hscan", ScanOptions.scanOptions().match("field*").count(5).build())) {
			while (hcursor.hasNext()) {
				hcursor.next();
				hcount++;
			}
		}
		if (hcount < 10) throw new AssertionError("hscan count=" + hcount);
	}

	void testRedisCallback() {
		strings.execute((RedisCallback<Object>) conn -> {
			conn.stringCommands().set("scn:cb:key".getBytes(), "cbval".getBytes());
			return null;
		});
		String val = strings.execute((RedisCallback<String>) conn -> {
			byte[] raw = conn.stringCommands().get("scn:cb:key".getBytes());
			return raw != null ? new String(raw) : null;
		});
		if (!"cbval".equals(val)) throw new AssertionError("callback val=" + val);
		// Test INFO command via low-level connection
		java.util.Properties info = strings.execute((RedisCallback<java.util.Properties>) conn -> conn.serverCommands().info());
		if (info == null || info.isEmpty()) throw new AssertionError("info empty");
	}

	void testExpirationTtl() {
		strings.opsForValue().set("scn:ttl:key", "expirable");
		Boolean result = strings.expire("scn:ttl:key", java.time.Duration.ofSeconds(300));
		if (!Boolean.TRUE.equals(result)) throw new AssertionError("expire failed");
		Long ttl = strings.getExpire("scn:ttl:key", TimeUnit.SECONDS);
		if (ttl == null || ttl <= 0) throw new AssertionError("ttl=" + ttl);
		// Test persist
		Boolean persisted = strings.persist("scn:ttl:key");
		if (!Boolean.TRUE.equals(persisted)) throw new AssertionError("persist failed");
		Long ttlAfter = strings.getExpire("scn:ttl:key", TimeUnit.SECONDS);
		if (ttlAfter == null || ttlAfter != -1) throw new AssertionError("ttlAfter=" + ttlAfter);
	}

	void testBitmapOps() {
		strings.delete("scn:bitmap");
		Boolean prev = strings.opsForValue().setBit("scn:bitmap", 7, true);
		if (Boolean.TRUE.equals(prev)) throw new AssertionError("bit7 was already set");
		Boolean bit7 = strings.opsForValue().getBit("scn:bitmap", 7);
		if (!Boolean.TRUE.equals(bit7)) throw new AssertionError("bit7 not set");
		Boolean bit0 = strings.opsForValue().getBit("scn:bitmap", 0);
		if (Boolean.TRUE.equals(bit0)) throw new AssertionError("bit0 should not be set");
	}

	void testAclAuthentication() {
		final String aclUser = "scntestuser";
		final String aclPass = "scnaclpass";
		// Create ACL user on port 6484
		RedisStandaloneConfiguration adminCfg = new RedisStandaloneConfiguration("localhost", 6484);
		LettuceConnectionFactory adminCf = new LettuceConnectionFactory(adminCfg);
		adminCf.afterPropertiesSet();
		try (RedisConnection c = adminCf.getConnection()) {
			// Create user with all permissions
			c.execute("ACL", "SETUSER".getBytes(), aclUser.getBytes(),
				"on".getBytes(), (">" + aclPass).getBytes(), "~*".getBytes(), "&*".getBytes(), "+@all".getBytes());
		}
		try {
			// Connect with username+password
			RedisStandaloneConfiguration aclCfg = new RedisStandaloneConfiguration("localhost", 6484);
			aclCfg.setUsername(aclUser);
			aclCfg.setPassword(RedisPassword.of(aclPass));
			LettuceConnectionFactory aclCf = new LettuceConnectionFactory(aclCfg);
			aclCf.afterPropertiesSet();
			try {
				org.springframework.data.redis.core.StringRedisTemplate t = new org.springframework.data.redis.core.StringRedisTemplate(aclCf);
				t.opsForValue().set("scn:acl:key", "aclval");
				if (!"aclval".equals(t.opsForValue().get("scn:acl:key"))) throw new AssertionError();
			} finally {
				aclCf.destroy();
			}
		} finally {
			// Cleanup: delete ACL user
			try (RedisConnection c = adminCf.getConnection()) {
				c.execute("ACL", "DELUSER".getBytes(), aclUser.getBytes());
			} catch (Exception ignored) {}
			adminCf.destroy();
		}
	}
}
