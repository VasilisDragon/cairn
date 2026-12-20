# Cairn resource controls

The public launchers still use the MCBot name in some settings and log messages.
If a command stops at startup, first check which command you ran.

| Command | What to check |
| --- | --- |
| `npm run test:unit` | The offline suite checks ports 25565 and 25575 for local listeners, even though it never joins a world. |
| `npm start` or `npm run phase0` | Use a numeric address for a private server on another machine. [Check the endpoint rules](#phase-1-local-paper-boundary). |
| Fabric single-player demo | Follow the [Fabric guide](../fabric-client/README.md#try-the-client-from-a-fresh-checkout). Its local brain uses a separate loopback connection. |

## Shared lock

The root offline suite and Mineflayer clients share one exclusive, machine-local lock for all Git worktrees
that use the same common object database. This prevents a baseline run, a root offline run, and a
resource-controlled Gradle job from overlapping. A second launcher fails closed and reports the active
owner's purpose, PID, and process start time.

Lock ownership is established by an atomic directory creation, then `owner.json` is atomically
renamed into that directory. Contenders treat the short initialization window as
non-reclaimable. The owner record contains a random owner ID, PID, process-start identity,
repository identity, acquisition time, purpose, and the applied resource controls. An owner is
reclaimed only when its PID is absent or its exact process-start identity no longer matches;
unreadable, malformed, foreign-machine, and unverifiable locks are never removed automatically.
Release also verifies the complete owner identity before renaming and deleting the lock directory.

Lock state is always under the repository's resolved common Git directory in production. Every
linked worktree therefore resolves the same location, and ambient environment cannot redirect it,
so independent top-level launches cannot evade serialization by choosing different directories.
Unit tests receive isolated roots only through the module's
identity-bound test-environment factory, which is not exposed by the CLI or live launchers. The
adjacent JSONL file records bounded acquire, contention, stale-reclaim, and release events without
command lines or credentials.

## Windows launchers

For the public client demo, use the Gradle wrapper shown in the
[Fabric instructions](../fabric-client/README.md). The separate Windows
resource controls below describe the scripts under [scripts/](../scripts/).

Resource-controlled PowerShell scripts
must be launched as the exact `-File` entrypoint of a dedicated PowerShell 7 process; in-process
invocation and `-NoExit` are refused before Job Object assignment. This keeps a reusable terminal
and programs launched from it outside MCBot's kill-on-close containment. PowerShell children inherit four
`MCBOT_RESOURCE_LOCK_*` values; these are ownership capabilities for local child processes, not
credentials, and must be propagated unchanged by sanitized child environments.

PowerShell launchers enforce `KILL_ON_JOB_CLOSE`, Idle priority, and one-core affinity as Job
Object limits, with immediate configuration readback. Those limits apply to every later Gradle
and Java descendant. Gradle's `org.gradle.priority=low` option is deliberately prohibited because
on Windows it launches the single-use daemon as BelowNormal instead of inheriting Idle. Canonical
Gradle waits continuously validate contained descendants and record the observed Java process.

Canonical Node live entrypoints load `config/low-impact-node.env` through Node's launch-time
`--env-file` option before startup, cap the V8 worker pool to one, and then import the lock
bootstrap. The bootstrap refuses a missing or non-1/2 `UV_THREADPOOL_SIZE`; it never sets that
variable in-process, because doing so after Node initialization cannot prove the libuv pool size.
Before acquiring the lock, the shared Node helper applies Idle priority and a one-core affinity to
the exact parent Node process through a bounded verifier and records the read-back affinity and
process-start identity. Child processes inherit that operating-system policy.

The public `check` and `test:det` commands use the same launch-time profile. Deterministic
evaluation also validates the cap itself, acquires or joins the repository-wide lease, and adds
the bootstrap, V8 cap, libuv cap, and exact lease quartet to every Node child and grandchild. A
raw or ambiguously capped deterministic launch fails before running a producer or changing a
report.

Harness cleanup snapshots both PID and process start time, waits a bounded period for natural
exit, and then revalidates the creation time and terminates through the same retained native
process handle. It never uses PID-based window-close messages. Fallback discovery is limited to MCBot command signatures;
unrelated Java programs (including RuneLite) are neither counted as MCBot clients nor cleanup
targets.

For a direct Gradle invocation, use `scripts/run-gradle-low-impact.ps1`, for example:

```powershell
pwsh -NoProfile -File scripts/run-gradle-low-impact.ps1 fabric-client test --offline
```

The wrapper uses the same exclusive lease, Idle/one-core scheduling, and one-worker Gradle limit.

## Phase-1 local Paper boundary

The [Mineflayer launcher](../src/runtime/live_client_admission.js)
checks that the configured endpoint is on a different machine before making
a connection. Use a numeric IP address for a private server that you are
authorized to automate. The check rejects hostnames, loopback and this
machine's own addresses. Check `MC_HOST` as well as `config.json` if the
address differs from the one you configured. Local Paper and RCON tests
remain disabled during this phase.

The root offline runner checks for local Minecraft and RCON listeners
on ports 25565 and 25575. If it finds a listener or cannot verify that
the ports are free, it stops before running tests. The check leaves other
processes alone. On Windows it checks the owner and start time with
`Get-NetTCPConnection` and process queries. On Linux it compares two
readings of `/proc/net/tcp` and `/proc/net/tcp6`.
