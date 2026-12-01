package com.bidtakeoff.messaging;

import java.util.List;

/** The body of a {@code takeoff.approved} event: the base-bid lines to post to accounting. */
public record TakeoffApprovedPayload(String documentId, String projectName, String approvedBy, List<Line> lines) {

    public record Line(int lineNo, String itemCode, String description, double quantity, String unit, String memo) {
    }
}
