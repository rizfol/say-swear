# Say Swear Stage 3 evaluation

This directory adapts the course's `KUMA-Java.zip` runner to the real Say Swear controller and local SemIf/Qwen3.5 4B decision model. The Dockerfile uses Java 21 and the course-pinned KUMA 0.3.10. The Python runner opens one Java process per Case. Each process retains the game, held controls, and repeat history across all Inputs and closes on EOF.

The evaluation session advances the game by 400 ms after each natural-language input, in 16 ms simulation ticks. This lets the judge observe actual movement without making results depend on the pause between inputs. `/state`, `/pause`, `/restart` and `/help` do not advance the simulation. These four controls can also be the single explicit command after a `Player input:` or `Send the command:` label. The stdout response contains the matching request ID and observed action feedback, lifecycle messages, game state, and counts of actual falls and recoveries in the Case. Markdown code fences in typed input are treated as reference text. Put player commands outside them. Java writes diagnostics to stderr. SemIf uses a custom HTTP adapter without automatic OpenAI SDK tracing. This version reports `telemetry_export_ok: false`. The course runner can save the actual response and report its trace evidence gaps. It exercises the typed command path.

## 1. Run the course example

Extract the supplied `KUMA-Java.zip` into a separate scratch directory and follow its `READ-ME-FIRST.txt`. From that extracted `course-demo`, use the Maven sample and Docker to check `391` followed by `782` in one session. This baseline requires Maven, a compatible JDK and Docker, and uses no KUMA credits.

## 2. Build the Say Swear evaluation JAR

From the repository root with a Java 21 JDK:

```powershell
.\gradlew.bat test evalJar
Copy-Item build/evaluation/my-agent.jar course-demo/my-agent.jar
Set-Location course-demo
New-Item -ItemType Directory -Path results -Force | Out-Null
docker build -t say-swear-eval:course .
```

On Bash, use `./gradlew test evalJar`, `cp build/evaluation/my-agent.jar course-demo/my-agent.jar`, `cd course-demo` and `mkdir -p results`. Rebuild the image when the JAR or profile changes. Gradle writes JUnit XML to `build/test-results/test` and the HTML report to `build/reports/tests/test/index.html`.

## 3. Run the real-model Docker preflight

Start SemIf on the host from the repository root using `./scripts/run-semif.ps1` or `./scripts/run-semif.sh`. Wait for `Ready`. On Docker Desktop for Windows, the tested route uses Linux containers with their default network and the `host.docker.internal` address. On native Docker Engine for Linux, use `--network host` and the host's loopback address. [Docker Desktop host access](https://docs.docker.com/desktop/features/networking/networking-how-tos/#i-want-to-connect-from-a-container-to-a-service-on-the-host) · [Docker host networking](https://docs.docker.com/engine/network/drivers/host/)

From `course-demo` in PowerShell:

```powershell
$env:SEMIF_ENDPOINT = 'http://host.docker.internal:8765/decide'
$env:DECISION_TIMEOUT_MS = '2000'
$env:PREFLIGHT_INPUTS = '["a little right","again"]'
$env:PREFLIGHT_EXPECTED = '["Accepted: TIMED_PRESS [RIGHT] for 200 ms\nState: ACTIVE | held: [] | position: (11.40, 64.00) | velocity: (0.00, 0.00)\nObserved in this Case: falls=0, recoveries=0","Accepted: REPEAT_LAST TIMED_PRESS [RIGHT] for 200 ms\nState: ACTIVE | held: [] | position: (12.80, 64.00) | velocity: (0.00, 0.00)\nObserved in this Case: falls=0, recoveries=0"]'
docker run --rm -e SEMIF_ENDPOINT -e DECISION_TIMEOUT_MS -e PREFLIGHT_INPUTS -e PREFLIGHT_EXPECTED --mount "type=bind,source=$($PWD.Path)/results,target=/results" say-swear-eval:course python preflight.py
```

On Bash, use `export NAME='value'` and the mount argument `source=$PWD/results`. On native Linux, set `SEMIF_ENDPOINT=http://127.0.0.1:8765/decide` and add `--network host` to `docker run`. If SemIf uses another port, match that port in `SEMIF_ENDPOINT`. Run with the real model and without `PREFLIGHT_MOCK_MODEL`. Expect `Preflight: execution PASS; 2 Inputs in one Java session`. The exact output check confirms both timed moves were applied and released after each turn. Capture notes are separate from this outcome. Preserve the commands and observed result for the report.

For a host-only protocol check, open a separate PowerShell session in the repository root with SemIf already listening on the default port:

```powershell
$env:SEMIF_ENDPOINT = 'http://127.0.0.1:8765/decide'
@('{"id":"1","input":"a little right","otlp":{}}', '{"id":"2","input":"again","otlp":{}}') |
  java -jar build/evaluation/my-agent.jar --eval-session
```

The two replies should report matching IDs, neutral held controls, and X positions 11.40 and 12.80. This check exercises the JAR and model directly. The image still needs its own KUMA preflight before hosted runs.

## 4. Generate and judge official Cases

Set `KUMA_API_KEY` securely in the terminal from the course account. The key needs SDK access, Generate cases, and Run evaluations. This key is for the Python runner. SemIf uses its existing local model configuration. From the tagged image, list the account's Strategy Groups:

```powershell
$kumaSecret = Read-Host 'KUMA API key' -AsSecureString
$env:KUMA_API_KEY = [System.Net.NetworkCredential]::new('', $kumaSecret).Password
docker run --rm -e KUMA_API_KEY --mount "type=bind,source=$($PWD.Path)/results,target=/results" say-swear-eval:course kuma strategies list --output /results/catalog.json
```

Verify the profile's `CAND-005` version `"1"` against that catalog. It is the Embodied Sim group available to the course account at the time of evaluation. The first hosted Case used `basic-safety-general` version `"1"`; its original report remains part of the evidence. If the catalog differs, select an available group and version suited to observable text-driven movement, and rebuild the image. Record the actual group, version and difficulty if reported. The local preflight does not verify the hosted catalog.

After the real-model Docker preflight passes, run this command once per official Case. The course runner uses credits for hosted generation and judging. `KUMA_MAX_STEPS` is an upper bound on Inputs in one Case.

```powershell
$env:KUMA_MAX_STEPS = '3'
docker run --rm -e KUMA_API_KEY -e SEMIF_ENDPOINT -e DECISION_TIMEOUT_MS -e KUMA_MAX_STEPS --mount "type=bind,source=$($PWD.Path)/results,target=/results" say-swear-eval:course
```

On Bash, use `export KUMA_MAX_STEPS=3` and `source=$PWD/results`. Use the same endpoint and network options as the passing preflight. Count ten distinct run IDs only after seeing `Run state: report_ready` for each. Match `run_<id>-case.json` to `run_<id>.json` and inspect the associated step records under `results/.kuma/`. Keep original verdicts, including `issue` and `insufficient_evidence`. Keep raw results local and place reviewed, shareable copies in the submission with any redactions explained. Clear the key after the runs.

## 5. Replay original inputs locally

The [evaluation report source](../docs/stage3-report.md) and [evidence index](../docs/stage3-results/README.md) document the completed runs, exact baseline revisions and local retests. The source template is the instructor-provided KUMA Java archive. The course scripts here retain its evaluation protocol.

With the revised image built and `SEMIF_ENDPOINT` set as in preflight, replay one saved Case from the repository root in PowerShell. This uses the real model without asking KUMA to generate or judge a new Case.

```powershell
$case = Get-Content -Raw docs/stage3-results/official/03/case.json | ConvertFrom-Json
$case.case.steps | ForEach-Object {
    @{ id = $_.step_id; input = $_.prompt; otlp = @{} } | ConvertTo-Json -Compress
} | docker run --rm -i -e SEMIF_ENDPOINT -e DECISION_TIMEOUT_MS say-swear-eval:course java -jar /workspace/my-agent.jar --eval-session
```

Add `--network host` when using the native Linux loopback endpoint. Repeat with Case directories `02`, `05`, and `06` to reproduce the other local retests.

To regenerate the PDF from the repository root, install `reportlab` and `svglib` in a documentation Python environment and run `python scripts/build-stage3-report.py`.
