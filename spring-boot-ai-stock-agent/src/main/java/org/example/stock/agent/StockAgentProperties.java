package org.example.stock.agent;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("stocks")
public record StockAgentProperties(@DefaultValue("500") int maxQuestionCharacters,
		@DefaultValue("10") int askPermitsPerMinute, @DefaultValue("60s") Duration askDeadline) {
}
