# The bot made charcoal. Why did the test fail?

The first scripted `make_charcoal` run ended with **`fail wrapper verdict`**.
The Fabric client produced charcoal, according to the experiment notes.
The test also required completion messages from each step. The parent
controller moved on too quickly for all those messages to appear.

The change let each step report completion before the parent advanced.
On the next run, the notes record all four completions (`craft_furnace`,
`place_furnace`, `smelt_charcoal` and `make_charcoal`) and a charcoal
inventory change from 0 to 1. The test passed. The first run has no
recorded count pair, so its exact yield remains unknown.

## Read the two outcomes separately

[attempts.csv](attempts.csv) transcribes the six runs in the May 31, 2026
Fabric R4 furnace and smelting report. Group by `charcoal_evidence` and
`verdict` to compare what the client produced with what the test accepted.

| Evidence of charcoal production | Passed | Failed |
| --- | ---: | ---: |
| Inventory counts rose from 0 to 1 | 3 | 0 |
| Production reported without counts | 0 | 1 |
| No production evidence recorded | 0 | 2 |

Both failures with no production evidence occurred in advisor trials.
The first call used up its token budget without a usable instruction.
The second parsed successfully but requested `stop/no_materials` despite
the local materials check. The third requested the task and the client
completed it. The smelting step and the parent both reported the same
0 to 1 change. Count that output once.

## Recreate the comparison

The harness restored a prepared world and cleared the player's inventory.
Each setup supplied one oak log and one oak plank for fuel.

- `scripted_smelt` started with a furnace already placed.
- `scripted_chain` supplied eight cobblestone and a crafting table
  instead. The scripted task had to craft and place the furnace first.
- `advisor_chain` used the same materials and table, with DeepSeek
  choosing the action. The client handled execution.

For a repeat, save inventory counts before the task and after taking the
output, even if the controller exits early. Record each completion message
and the final test verdict separately.

The key is `mode` plus `attempt`. Blanks mean unreported. Log and plank
columns count inventory items. Waits are approximate milliseconds until
furnace output was ready. The archive contains the report without the
original client logs. The controller and advisor settings changed between
attempts, so these rows describe debugging runs. Keep them separate from
the [later workstation controls](../README.md#seventeen-controlled-workstation-cases).
