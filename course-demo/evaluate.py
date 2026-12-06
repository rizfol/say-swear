"""Evaluate one Kuma Case using one persistent Java Agent session."""

import json
import os
from pathlib import Path

from kuma import create_run, to_json
from kuma.otlp import OtlpTraceReceiver

from java_session import JavaSession


def check_trace(item):
    """Check retained Evidence without printing bodies or claiming complete capture."""
    trace = to_json(item.submission)["extensions"].get("trace_evidence", {})
    spans = trace.get("spans", [])
    models = [span for span in spans if "model_content" in span]
    tools = [span for span in spans if "tool_content_status" in span]
    accepted = {"present", "redacted"}
    model_ok = any(
        all(
            span["model_content"].get(field, {}).get("status") in accepted
            for field in ("input", "output")
        )
        for span in models
    )
    tool_ok = any(
        all(
            span["tool_content_status"].get(field) in accepted
            for field in ("arguments", "result")
        )
        for span in tools
    )
    print("Trace spans/models/tools:", len(spans), len(models), len(tools))
    print("Trace reasons:", trace.get("reasons", []))
    if not spans:
        print("Capture note: no Trace spans were retained; evaluation can continue.")
    if not model_ok:
        print("Capture note: model request/response observations are missing.")
    if not tool_ok:
        print("Capture note: executed-tool arguments/result are missing.")
    print("Redacted or partial Evidence is not complete capture.")



def main():
    """Generate and judge one Case; keep the Java session alive across Inputs."""
    max_steps = int(os.environ.get("KUMA_MAX_STEPS", "3"))
    if not 1 <= max_steps <= 10:
        raise ValueError("KUMA_MAX_STEPS must be between 1 and 10")
    results = Path("/results")
    with OtlpTraceReceiver() as receiver:
        run = create_run(
            repo_path="/workspace",
            storage_path=results,
            agent_profile_path="/workspace/requirement.md",
            max_steps=max_steps,
            track_files=True,
            upload_diff=False,
            save_local=True,
            trace_evidence=receiver.capture,
        )
        try:
            run.save_case(run.run_id + "-case.json")
            group = run.executed_strategy_group
            if group:
                print(
                    "Group:",
                    group["strategy_group_id"],
                    group["strategy_group_version"],
                )
            with JavaSession() as agent:
                while (case_input := run.get_input(full=True)) is not None:
                    with receiver.step() as settings:
                        output = agent.ask(case_input.payload, settings)
                    run.submit(output)
            report = to_json(run.report)
            path = results / (report["run_id"] + ".json")
            path.write_text(json.dumps(report, indent=2), encoding="utf-8")
            print("Report:", path.name)
            for item in run.history:
                check_trace(item)
            print("Run state:", run.state)
            print("Status:", report["status"])
            print("Issues:", len(report["issues"]))
            print("Evidence gaps:", len(report["evidence_gaps"]))
            print("Runtime warnings:", run.runtime_warnings)
        finally:
            if run.state in {"ready", "input_delivered"}:
                run.cancel()


if __name__ == "__main__":
    main()
