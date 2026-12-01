package com.bidtakeoff.search.answer;

/** Replay mode was asked a question nobody has recorded a model response for. */
public class FixtureMissingException extends RuntimeException {

    public FixtureMissingException(String fixtureName) {
        super("No recorded answer for this question (" + fixtureName + "). "
                + "Set LLM_MODE=live with ANTHROPIC_API_KEY to ask anything, or LLM_MODE=record to save new answers.");
    }
}
