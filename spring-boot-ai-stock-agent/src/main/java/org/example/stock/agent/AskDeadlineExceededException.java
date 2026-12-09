package org.example.stock.agent;

/** An ask reached its deadline before the next model round. */
class AskDeadlineExceededException extends RuntimeException {

	AskDeadlineExceededException() {
		super("The ask deadline has passed.");
	}

}
