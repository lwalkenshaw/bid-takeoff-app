# Extraction eval

## Recorded Claude responses: PASS

Real model output for the two sample documents, replayed. The scan's last two rows are too damaged to read, and the model left them out instead of guessing: that is the recall it costs.

Recall 78% (min 75%) · raw precision 100% · field accuracy 100%  
Wrong items caught by the checks: 0 · silent errors: 0 (must be 0) · false alarms: 0

### Roof panels spec (clean vector PDF)

| Item | Verdict | Flags |
|---|---|---|
| R-1 Standing seam roof panels, 2 in. seam (12450 SF) | correct | - |
| R-2 Panel ridge cap (310 LF) | correct | - |
| R-3 Eave trim with continuous cleat (640 LF) | correct | - |
| F-1 Parapet counterflashing, 16 oz copper (420 LF) | correct | - |
| ALT-2 Alternate No. 2: aluminum pad-style snow guards (85 EA) | correct | ALTERNATE |

### Wall panels spec (bad scan, image only)

| Item | Verdict | Flags |
|---|---|---|
| W-1 Insulated metal wall panels, 3 in. thick, foamed-insulation core (8200 SF) | correct | QTY_OCR_AMBIGUOUS, LOW_OCR_CONFIDENCE, LOW_MODEL_CONFIDENCE |
| W-2 ACM rainscreen panels, 4 mm, route and return (2350 SF) | correct | QTY_OCR_AMBIGUOUS, LOW_OCR_CONFIDENCE, LOW_MODEL_CONFIDENCE |

Missed: W-3 Panel corner trim; E-1 Entrance canopy fascia, 0.063 in.

## Seeded mistakes: PASS

Hand-written responses containing the mistakes a model makes: an invented item, a guessed quantity on an unreadable row, a malformed item. This run is about the checks, not the model: every wrong item must be blocked or rejected.

Recall 78% (min 75%) · raw precision 78% · field accuracy 100%  
Wrong items caught by the checks: 2 · silent errors: 0 (must be 0) · false alarms: 0

### Roof panels spec (clean vector PDF)

| Item | Verdict | Flags |
|---|---|---|
| R-1 Standing seam roof panels, 2 in. seam (12450 SF) | correct | - |
| R-2 Panel ridge cap (310 LF) | correct | - |
| R-3 Eave trim with continuous cleat (640 LF) | correct | - |
| F-1 Parapet counterflashing, 16 oz (420 LF) | correct | - |
| ALT-2 Pad-style snow guards (Alternate No. 2) (85 EA) | correct | ALTERNATE |
| ? Box gutter, 6 in., with downspouts (280 LF) | WRONG, caught by the checks | UNGROUNDED |

Rejected by schema validation: 1

### Wall panels spec (bad scan, image only)

| Item | Verdict | Flags |
|---|---|---|
| W-1 Insulated metal wall panels, 3 in. (8200 SF) | correct | QTY_OCR_AMBIGUOUS, LOW_OCR_CONFIDENCE |
| W-2 ACM rainscreen panels, 4 mm (2350 SF) | correct | QTY_OCR_AMBIGUOUS, LOW_OCR_CONFIDENCE |
| W-3 Panel corner trim (400 LF) | WRONG, caught by the checks | QTY_NOT_IN_SOURCE, LOW_OCR_CONFIDENCE, LOW_MODEL_CONFIDENCE |

Missed: W-3 Panel corner trim; E-1 Entrance canopy fascia, 0.063 in.
