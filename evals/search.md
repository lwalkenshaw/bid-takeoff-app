# Search eval: PASS

23 questions over both sample documents at once. A question passes when one of the top 3 passages is on the expected page and contains the expected text.

| Search | Keyword questions recall@3 | MRR | Paraphrase questions recall@3 |
|---|---|---|---|
| Keyword only (BM25) | 100% (min 80%) | 1.00 | 0% (not gated) |
| Hybrid (BM25 + all-MiniLM-L6-v2, rank fusion) | 100% (min 80%) | 1.00 | 78% (min 60%) |

Paraphrase questions avoid the document's own words on purpose ("guarantee" for "warranty"). Keyword search cannot find them; that gap is what the vectors are for.

| Question | Kind | Keyword rank | Hybrid rank | Similarity | Top hybrid hit |
|---|---|---|---|---|---|
| What gauge are the standing seam roof panels? | keyword | 1 | 1 | 0.72 | spec-07-41-13-roof-panels.pdf p2: 2.1 STANDING SEAM ROOF PANELS. 24 gauge Galvalume coated steel, 16 in. wide pane |
| What is the parapet counterflashing made of? | keyword | 1 | 1 | 0.71 | spec-07-41-13-roof-panels.pdf p3: F-1 07 62 00 Parapet counterflashing, 16 oz Copper - Natural 420 LF |
| Is the snow guard alternate in the base bid? | keyword | 1 | 1 | 0.56 | spec-07-41-13-roof-panels.pdf p3: ALT-2 07 72 53 Alternate No. 2: pad-style snow guards (NOT |
| How long is the finish warranty? | keyword | 1 | 1 | 0.52 | spec-07-41-13-roof-panels.pdf p1: 1.4 WARRANTY. Manufacturer's 20 year finish warranty and installer's 2 year work |
| What submittals are required? | keyword | 1 | 1 | 0.54 | spec-07-41-13-roof-panels.pdf p1: 1.3 SUBMITTALS. Submit shop drawings showing panel layout, seam details and fast |
| How many LF of ridge cap? | keyword | 1 | 1 | 0.62 | spec-07-41-13-roof-panels.pdf p3: R-2 07 41 13 Panel ridge cap Galvalume steel 24 PVDF Zinc Gray 310 LF |
| Who has to verify the bid quantities? | keyword | 1 | 1 | 0.66 | spec-07-41-13-roof-panels.pdf p3: PART 3 - BID QUANTITY SCHEDULE |
| What color is the roof panel finish? | keyword | 1 | 1 | 0.62 | spec-07-41-13-roof-panels.pdf p2: 2.1 STANDING SEAM ROOF PANELS. 24 gauge Galvalume coated steel, 16 in. wide pane |
| How thick are the insulated wall panels? | keyword | 1 | 1 | 0.64 | scan-07-42-13-wall-panels.pdf p1: 2.1 INSULATED METAL WALL PANELS. 3 in. thick toamed-insulation-core panels with  |
| What finish do the ACM rainscreen panels have? | keyword | 1 | 1 | 0.70 | scan-07-42-13-wall-panels.pdf p1: 22 ACM RAINSCREEN. 4 mm aluminum composite material panels, route and return, fi |
| What gauge is the corner trim? | keyword | 1 | 1 | 0.68 | scan-07-42-13-wall-panels.pdf p1: 2.3 TRIM. Outside and inside corner trim, 24 gauge galvanized steel, finish to m |
| Entrance canopy fascia | keyword | 1 | 1 | 0.53 | scan-07-42-13-wall-panels.pdf p1: E1 [074213 \| Ervance canopy fascia 0063in \| AUminum ij -__ Clear anode” _\|* EA |
| Gal | keyword | 1 | 1 | - | scan-07-42-13-wall-panels.pdf p1: 2.3 TRIM. Outside and inside corner trim, 24 gauge galvanized steel, finish to m |
| alum | keyword | 1 | 1 | 0.27 | scan-07-42-13-wall-panels.pdf p1: 22 ACM RAINSCREEN. 4 mm aluminum composite material panels, route and return, fi |
| How long is the guarantee? | paraphrase | not found | 2 | 0.32 | spec-07-41-13-roof-panels.pdf p1: 1.3 SUBMITTALS. Submit shop drawings showing panel layout, seam details and fast |
| Who checks the amounts? | paraphrase | not found | 1 | 0.30 | spec-07-41-13-roof-panels.pdf p3: PART 3 - BID QUANTITY SCHEDULE |
| What paperwork do we have to send in before fabrication? | paraphrase | not found | 2 | 0.44 | spec-07-41-13-roof-panels.pdf p3: END OF SECTION 07 41 13 |
| What keeps ice from sliding off the roof? | paraphrase | not found | not found | - | spec-07-41-13-roof-panels.pdf p1: SECTION 07 41 13 - METAL ROOF PANELS |
| Can we rely on the listed amounts? | paraphrase | not found | 2 | 0.32 | scan-07-42-13-wall-panels.pdf p1: E1 [074213 \| Ervance canopy fascia 0063in \| AUminum ij -__ Clear anode” _\|* EA |
| What is left out of the main offer? | paraphrase | not found | 2 | 0.31 | scan-07-42-13-wall-panels.pdf p1: 2.3 TRIM. Outside and inside corner trim, 24 gauge galvanized steel, finish to m |
| What coating is specified? | paraphrase | not found | 2 | 0.44 | scan-07-42-13-wall-panels.pdf p1: 2.3 TRIM. Outside and inside corner trim, 24 gauge galvanized steel, finish to m |
| How deep is the cladding? | paraphrase | not found | 2 | 0.27 | spec-07-41-13-roof-panels.pdf p2: 2.1 STANDING SEAM ROOF PANELS. 24 gauge Galvalume coated steel, 16 in. wide pane |
| What shade is the cladding? | paraphrase | not found | not found | - | spec-07-41-13-roof-panels.pdf p2: 2.1 STANDING SEAM ROOF PANELS. 24 gauge Galvalume coated steel, 16 in. wide pane |
