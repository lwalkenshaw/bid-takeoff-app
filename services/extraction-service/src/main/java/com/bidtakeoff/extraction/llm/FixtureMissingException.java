package com.bidtakeoff.extraction.llm;

/** Replay mode was asked for a document nobody has recorded a model response for. */
public class FixtureMissingException extends RuntimeException {

    public FixtureMissingException(String fixtureName) {
        super("No recorded model response for this document (" + fixtureName + "). "
                + "Set LLM_MODE=live with ANTHROPIC_API_KEY to extract any document, or LLM_MODE=record to save new responses.");
    }
}
