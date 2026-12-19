# Did we collect the log we just broke?

I wanted 20 logs. I also wanted to know whether the bot could get back to
a particular dropped log after its first route failed. One run made it
clear why I needed to score those questions separately.

## Three recorded Fabric cases

These are observations from controlled gameplay runs in August 2026,
separate from the Mineflayer CSVs. Each started with 19 logs.

| Case | What happened | Final logs | Credit for the original drop |
| --- | --- | ---: | --- |
| Reachable | The side route was empty. One handoff to the 3D planner led to the tracked item and a matching inventory gain. | 20 | Yes |
| Blocked | The same handoff found no reachable pickup cell on the first attempt. The bot stopped without inventing a route. | 19 | No |
| Misleading gain | The bot reached the pickup position but couldn't confirm collection. A different drop later supplied the twentieth log. | 20 | No |

## How the example scores a pickup

The [recovery state](GatherTreeOwnedDropRecoveryState.java) pairs an
inventory increase with a decrease or disappearance of the tracked item
stack during the same command and pickup attempt. The player must be
within two blocks horizontally and two vertically when the stack shrinks
or disappears. Either observation can arrive first, up to 300 ms apart.

Those thresholds were choices for this experiment. Unrelated changes
inside the same window can still coincide. If an API only reports the
inventory count, you can score the inventory goal and leave the source
of the gain unknown.

## Run the synthetic cases

The [13 tests](GatherTreeOwnedDropRecoveryStateTest.java) feed simulated
observations into the archived logic. They cover packet ordering, late
gains, stack merges and changes of identity. The three runs above are
historical summaries. The tests don't replay those worlds.

From the repository root, use JDK 21 and replace `junit.jar` in both
commands with the path to [JUnit Platform Console Standalone 1.11.4](https://repo.maven.apache.org/maven2/org/junit/platform/junit-platform-console-standalone/1.11.4/junit-platform-console-standalone-1.11.4.jar).
The compiler reads two tracker classes from the public Fabric source
tree. No game client, server or model is needed.

```sh
javac --release 21 -cp junit.jar -d build/owned-drop -sourcepath fabric-client/src/main/java research/owned-drop/GatherTreeOwnedDropRecoveryState.java research/owned-drop/GatherTreeOwnedDropRecoveryStateTest.java
java -jar junit.jar execute --class-path build/owned-drop --select-class com.mcbot.fabricclient.GatherTreeOwnedDropRecoveryStateTest --fail-if-no-tests
```

I ran these with JDK 21.0.11 and all 13 tests passed.
