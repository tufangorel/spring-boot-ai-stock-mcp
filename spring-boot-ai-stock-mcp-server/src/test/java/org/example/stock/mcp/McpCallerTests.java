package org.example.stock.mcp;

import java.util.List;
import java.util.Map;

import io.modelcontextprotocol.common.McpTransportContext;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.function.ServerRequest;

import static org.assertj.core.api.Assertions.assertThat;

class McpCallerTests {

	@Test
	void usesTheHeaderOfTheMcpPost() {
		assertThat(McpCaller.of(McpCaller.context(request(" cursor ")))).isEqualTo("cursor");
	}

	@Test
	void sharesAnonymousWhenTheHeaderIsMissingOrBlank() {
		assertThat(McpCaller.of(McpCaller.context(request(null)))).isEqualTo(McpCaller.ANONYMOUS);
		assertThat(McpCaller.of(McpCaller.context(request("  ")))).isEqualTo(McpCaller.ANONYMOUS);
	}

	@Test
	void usesAnonymousWithoutATransportContext() {
		assertThat(McpCaller.of(null)).isEqualTo(McpCaller.ANONYMOUS);
		assertThat(McpCaller.of(McpTransportContext.EMPTY)).isEqualTo(McpCaller.ANONYMOUS);
		assertThat(McpCaller.of(McpTransportContext.create(Map.of("stocks.caller", 7)))).isEqualTo(McpCaller.ANONYMOUS);
	}

	private static ServerRequest request(String userId) {
		MockHttpServletRequest servletRequest = new MockHttpServletRequest("POST", "/mcp");
		if (userId != null) {
			servletRequest.addHeader(McpCaller.HEADER, userId);
		}
		return ServerRequest.create(servletRequest, List.of());
	}

}
