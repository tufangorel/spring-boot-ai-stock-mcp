package org.example.stock.mcp;

import java.util.regex.Pattern;

/**
 * Rejects a question sent to symbol search. A company name or a ticker, such as {@code aselsan} or {@code turk hava},
 * is still searched. TradingView is not called when this rejects the text.
 */
final class SymbolLookup {

	static final String REJECTION = "Give a company name or ticker, not a question.";

	private static final Pattern QUESTION_WORD = Pattern.compile(
			"\\b(?:how|what|why|when|where|who|is|are|was|weather|wheather|today|bugün|nasıl)\\b",
			Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);

	private SymbolLookup() {
	}

	static void reject(String text) {
		if (text.indexOf('?') >= 0 || text.indexOf('!') >= 0 || QUESTION_WORD.matcher(text).find()) {
			throw new IllegalArgumentException(REJECTION);
		}
	}

}
