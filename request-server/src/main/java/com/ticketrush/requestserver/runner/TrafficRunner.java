package com.ticketrush.requestserver.runner;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import com.ticketrush.requestserver.config.TrafficProperties;
import com.ticketrush.requestserver.mode.NormalTrafficRunner;
import com.ticketrush.requestserver.mode.TrafficMode;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class TrafficRunner implements ApplicationRunner {

	private final TrafficProperties trafficProperties;
	private final NormalTrafficRunner normalTrafficRunner;

	@Override
	public void run(ApplicationArguments args) throws Exception {
		if (trafficProperties.mode() == TrafficMode.NORMAL) {
			normalTrafficRunner.run();
			return;
		}

		throw new IllegalArgumentException("지원하지 않는 모드입니다.");
	}
}
