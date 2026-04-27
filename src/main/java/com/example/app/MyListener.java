package com.example.app;

import java.util.concurrent.CountDownLatch;

import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

@Component
public class MyListener implements MessageListener {

	private final CountDownLatch latch = new CountDownLatch(1);
	private volatile String lastMessage;

	@Override
	public void onMessage(Message message, byte[] pattern) {
		this.lastMessage = new String(message.getBody());
		latch.countDown();
	}

	public CountDownLatch getLatch() {
		return latch;
	}

	public String getLastMessage() {
		return lastMessage;
	}
}
