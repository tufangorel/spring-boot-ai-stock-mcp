package org.example.stock.mcp;

import java.util.regex.Pattern;

/**
 * Rejects a tool argument that uses a letter from outside English and Turkish. A ticker, a company name, and an
 * English or Turkish sentence pass. The data providers are not called when this rejects the text.
 */
final class QuestionLanguage {

	static final String REJECTION = "The text must be in English or Turkish.";

	/** A letter that is neither English nor Turkish. {@code ı} is the Turkish dotless i. */
	private static final Pattern FOREIGN_LETTER = Pattern.compile("[\\p{L}&&[^A-Za-zÇĞİÖŞÜçğıöşüı]]");

	private QuestionLanguage() {
	}

	static void reject(String text) {
		if (FOREIGN_LETTER.matcher(text).find()) {
			throw new IllegalArgumentException(REJECTION);
		}
	}

}
