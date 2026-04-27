package com.example.app;

import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

@Service
public class GreetingService {

	private final AtomicInteger calls = new AtomicInteger(0);

	@Cacheable("greetings")
	public String greet(String name) {
		calls.incrementAndGet();
		return "Hello, " + name + "!";
	}

	public int getCallCount() {
		return calls.get();
	}
}
