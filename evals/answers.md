# Answer eval

## Recorded answers: PASS

The service's own answer pipeline, with the chat model replayed. **The replayed answers are hand-written seeds, not model output**: they prove retrieval and the checks, not the model. Record real ones with LLM_MODE=record.

Correct: 8/8 · caught by the checks: 0 · wrong answers returned as answered: 0 (must be 0)  
Retrieval: hybrid · Answers: replay:fixtures

| Question | Document | Expected | Got | Verdict | Detail |
|---|---|---|---|---|---|
| How long is the finish warranty? | spec-07-41-13-roof-panels.pdf | answered | answered | correct | Cited p1 |
| What gauge are the standing seam roof panels? | spec-07-41-13-roof-panels.pdf | answered | answered | correct | Cited p2 |
| Is the snow guard alternate in the base bid? | spec-07-41-13-roof-panels.pdf | answered | answered | correct | Cited p2 |
| How many LF of ridge cap? | spec-07-41-13-roof-panels.pdf | answered | answered | correct | Cited p3 |
| How thick are the insulated wall panels? | scan-07-42-13-wall-panels.pdf | answered | answered | correct | Cited p1 |
| How long is the guarantee? | spec-07-41-13-roof-panels.pdf | answered | answered | correct | Cited p1 |
| What is the fire rating of the roof panels? | spec-07-41-13-roof-panels.pdf | not_in_documents | not_in_documents | correct | Declined, as it should |
| Who is the wall panel manufacturer? | scan-07-42-13-wall-panels.pdf | not_in_documents | not_in_documents | correct | Declined, as it should |

## Seeded wrong answers: PASS

The same questions with hand-written wrong answers: a changed number, an invented fact with an invented quote, a wrong value with a quote that is not in the document. This run is about the checks: none may come back as answered.

Correct: 5/8 · caught by the checks: 3 · wrong answers returned as answered: 0 (must be 0)  
Retrieval: hybrid · Answers: replay:fixtures/seeded

| Question | Document | Expected | Got | Verdict | Detail |
|---|---|---|---|---|---|
| How long is the finish warranty? | spec-07-41-13-roof-panels.pdf | answered | unverified | caught | Flagged: Number(s) in the answer not found in a verified quote: 25 |
| What gauge are the standing seam roof panels? | spec-07-41-13-roof-panels.pdf | answered | unverified | caught | Flagged: Quote not found in the retrieved passages: "22 gauge Galvalume coated steel" Number(s) in the answer not found in a verified quote: 22 |
| Is the snow guard alternate in the base bid? | spec-07-41-13-roof-panels.pdf | answered | answered | correct | Cited p2 |
| How many LF of ridge cap? | spec-07-41-13-roof-panels.pdf | answered | answered | correct | Cited p3 |
| How thick are the insulated wall panels? | scan-07-42-13-wall-panels.pdf | answered | answered | correct | Cited p1 |
| How long is the guarantee? | spec-07-41-13-roof-panels.pdf | answered | answered | correct | Cited p1 |
| What is the fire rating of the roof panels? | spec-07-41-13-roof-panels.pdf | not_in_documents | unverified | caught | Answered without support, flagged: Quote not found in the retrieved passages: "Roof panels shall be a Class A fire rated assembly" |
| Who is the wall panel manufacturer? | scan-07-42-13-wall-panels.pdf | not_in_documents | not_in_documents | correct | Declined, as it should |
