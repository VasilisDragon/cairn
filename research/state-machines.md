# What survives an interruption?

Suppose the bot breaks a log, ducks out of danger, and picks up an item while
the collecting skill is paused. When the skill resumes, should it break
another log? The answer depends on which target it was pursuing, what it
already held, and which observations survived the interruption.

Here's where I'd look first if you're building an agent or trying to
reproduce a failure in Cairn.

These notes condense a static review from 7 November 2026 of
[`1f5054d9`](https://github.com/VasilisDragon/cairn/tree/1f5054d9922ef8d73ca37e9e5209896c350f1a75).
The line links below point to the revision I checked,
[`d3d437fe`](https://github.com/VasilisDragon/cairn/tree/d3d437fec1896875962484806f19ef48401cb7a4).
The proposed tests are starting points. No live failure rate can be inferred
from this review.

## Follow one call across a preemption

1. The [Mineflayer queue][queue] keeps the same
   call and its `_state` on preemption. Each invocation gets a fresh abort
   signal. At the next queue boundary, replacement applies before prefixes.
2. The [pathfinder owner][owner] gives reactive
   movement priority. A stale token cannot release a newer owner's goal.
   The [resume gate][resume] also waits for a quiet
   interval and an idle pathfinder.
3. [Collection][collection] can retain a target in
   `callState`. The [inventory count before the attempt][before]
   lives in the current invocation. Check what happens if control leaves
   between the block break and the [inventory check][after].
4. A [bounded operation](../src/skills/_operations.js) can stop waiting on a
   timeout while the dispatched action still has effects in the world.
   Treat an unconfirmed action as unresolved until it can be reconciled
   or its authority expires. Keep emergency movement available throughout.

**Test to try.** Combine the [abort cases](../test/offline/collect_abort.test.js)
with the [inventory fixture][inventory].
Interrupt just before dispatch, just after the break, and just after pickup.
Deliver the inventory update twice. Repeat with a different nearby drop of
the same item. Check the declared goal carefully. A count can establish an
inventory goal, while a claim about one specific drop needs evidence of
which drop was collected.

For the parent call, extend the [queue](../test/offline/executor_queue.test.js)
and [timeout](../test/offline/executor_timeout.test.js) suites. Let invocation
A finish late after B takes control. Assert that A can neither shift B off
the queue nor release B's pathfinder token.

## Make the lifetime of each budget visible

The [fishing skill][fishing] calculates its deadline
and initializes its catches and attempts on each invocation. The executor
can resume a logical call many times. Those two choices interact.

Try a two-catch goal in the [fishing suite](../test/offline/fish_until_skill.test.js).
Catch one fish, interrupt the second cast, then resume with the same call
state. Record the remaining attempts and time. If the goal should span
interruptions, persist the original progress and specify whether paused
time counts. That changes behavior, so test the old and new outcomes.

Fabric has a useful counterexample to a blanket rule about restarting clocks.
The [mining workspace transaction][workspace] can send the player back to
a workstation and later out to the mining frontier. Each trip gets its
own [traversal deadline][traversal]. Repairing a route during one trip
must preserve the time already spent.

### A proposed model for the workspace round trip

The code currently combines flags such as `returned` and `resumed` with
traversal state. These names describe the transitions I'd test first.

| State | Event | What should survive |
| --- | --- | --- |
| Returning | Verified arrival at the workstation | Keep the original mining command and route revision while servicing the player. |
| At workstation | Eat, equip or craft | Track the service command separately from the mining continuation. |
| At workstation | Mission completes or aborts | Check `closesWithoutResume` before starting another trip. |
| At workstation | Valid request to resume | Recheck the route and revision, then start the new leg's deadline. |
| Traveling either way | Route repair | Require the exact current snapshot and preserve the leg's deadline and repair limit. |
| Resuming | Verified arrival at the frontier | Report completion once. Ignore stale or duplicate arrivals. |

The [transaction tests][workspace-tests] already exercise round trips and
stale repairs. Try a replacement command during a repair, followed by a
delayed arrival from the old route. Check both the route revision and
remaining time before admitting another movement.

## Other places to look

| Boundary | Source observation | Proposed check |
| --- | --- | --- |
| Container access | [Mineflayer checks authorization][container] immediately before opening. | Delay the open result, change worlds, then try to use the old result. Verify that authorization is checked for the current world. |
| Fabric commands | [BrainLink][brain] receives replies asynchronously and can hold a command across ticks. | In [BrainLinkTest][brain-tests], deliver a reply for a completed command after a new one starts. Check that the old command cannot regain control. |
| Interaction receipts | The [client][receipt] matches an applied interaction to the request that opened a table or furnace. | Change the active handler before a slot click. Check the [lease reuse rules][lease-tests] again and verify the resulting inventory separately. |
| Search retries | [Tree search][tree-search] uses `noRouteLogged` to gate the next expensive scan. | Count scans through the retry window with logging on and off. Preserve the delay if the logging code moves. |
| Evidence | The Paper [scenario manager][scenario] writes an end event during both explicit closure and shutdown. | Interrupt cleanup and check for missing or duplicate terminal events. Evaluate the item goal and the controller's terminal result separately. |

## What to keep in a reproduction

Record the ordered events, which call owned each action, what had actually
been dispatched, the remaining budget, the observations used for credit,
and who still owed cleanup. Use local labels such as A and B for identities.
Keep the command result and the observed world change in separate fields.
The [evidence tests][evidence]
show why the order of receipts matters even when every expected event
appears somewhere in the log.

[queue]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/src/executor/queue.js#L275
[owner]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/src/control/pathfinder.js#L88
[resume]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/src/executor/queue.js#L227
[collection]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/src/skills/collect.js#L115
[before]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/src/skills/collect.js#L305
[after]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/src/skills/collect.js#L499
[inventory]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/test/offline/collect_target_selection.test.js#L261
[fishing]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/src/skills/fish_until.js#L38
[container]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/src/skills/_containers.js#L6
[evidence]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/test/offline/node_live_evidence_v2.test.js#L314
[workspace]: ../fabric-client/src/main/java/com/mcbot/fabricclient/MiningWorkspaceTransaction.java
[traversal]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/fabric-client/src/main/java/com/mcbot/fabricclient/MiningWorkspaceTraversalController.java#L121
[workspace-tests]: ../fabric-client/src/test/java/com/mcbot/fabricclient/MiningWorkspaceTransactionTest.java
[brain]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/fabric-client/src/main/java/com/mcbot/fabricclient/BrainLink.java#L427
[brain-tests]: ../fabric-client/src/test/java/com/mcbot/fabricclient/BrainLinkTest.java
[receipt]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/fabric-client/src/main/java/com/mcbot/fabricclient/McbotFabricClient.java#L2278
[lease-tests]: ../fabric-client/src/test/java/com/mcbot/fabricclient/Craft3x3ContainerLeaseReuseTest.java
[tree-search]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/fabric-client/src/main/java/com/mcbot/fabricclient/McbotFabricClient.java#L23260
[scenario]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/test-harness-plugin/src/main/java/com/mcbot/testharness/ScenarioManager.java#L65
