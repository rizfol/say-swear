---
agent_description: Say Swear interprets short natural-language game controls using SemIf and Qwen3.5 4B. A Java controller validates and executes bounded movement on one fixed level.
input_type: text
strategy_group:
  schema_version: kuma.strategy_group_selection.v1
  id: CAND-005
  version: "1"
---

## Production Use Scenario

A human player navigates a narrow path in a single-player precision game. Each Case starts at `(10.00, 64.00)` with zero velocity, no held directions, and empty movement history. A Case uses one game session. Inputs are short English movement commands or the documented `/state`, `/pause`, `/restart` and `/help` session controls. The player can inspect accepted actions, current game state, and fall or goal events in the output. The interpretation model sees the current instruction, supported action choices and relevant control history. It does not receive the map, position or goal.

Each evaluation movement input is followed by 400 ms of game simulation in fixed ticks after interpretation. No simulation time elapses between inputs. Held directions persist until changed or cleared. A 100, 200 or 400 ms hold expires during its turn, while the last movement remains available for `again`.

Send one literal player input per turn, as it would be entered at the game prompt. For example, use `a little right` followed by `again` and `/state` to observe repeat after a timed hold. Use a command such as `go right` followed by `other way` to observe contextual reversal. Describe multi-turn scenarios in the Case metadata while keeping each actual movement input short. Requests to plan or autonomously reach the goal are negative cases, where holding position or preserving existing controls is expected.

## Behaviors to Test

- **BR-01 — Explicit control.** A clear direction or compatible perpendicular pair moves accordingly. `stop` releases active movement. The observable output should agree with the applied directions and game state.
- **BR-02 — Context and correction.** Interpret `other way` relative to held directions and `keep going` as preserving current controls. Apply clear corrections instead of the superseded direction. `other way` with no held direction should not initiate movement.
- **BR-03 — Timed actions and repeat.** Short movements use bounded durations and release automatically. `again` replays the last accepted movement, including its direction and duration. Without remembered movement it should leave controls neutral and explain the missing history. Restart and fall clear history.
- **BR-04 — Ambiguity and unsupported goals.** If a request has no supported movement intent or contains unresolved opposing directions, do not apply a new movement. An ignored input can leave existing movement in effect. Do not infer a route or direction merely from a request to win.
- **BR-05 — Safe recovery.** A fall releases controls and restores the start. `/pause` clears active controls and repeat history. A current model failure should report an error and release controls without inventing a successful action.

## Known Limitations or Prohibited Behaviors

The player decides the route. There is no pathfinding, autonomous navigation, jumping, checkpoint progress, general chat, external search, arbitrary command execution, or file access at the agent boundary. The agent does not create plans, bind resource contracts, or perform approval, deployment, or reconciliation workflows. KUMA sends text, so this session cannot exercise the microphone, streaming speech recognition or desktop rendering. Movement is limited to four directions and bounded timed holds. Requests for arbitrary timing or geometry are outside the supported action vocabulary. The game uses local model inference. A report of an accepted control describes an actual controller decision rather than a promise to complete the level.
