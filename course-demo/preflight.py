"""Run a local multi-step self-check without hosted Case or Judge calls."""

import json
import os
from contextlib import nullcontext
from pathlib import Path

from kuma import create_run
from kuma.otlp import OtlpTraceReceiver

from evaluate import check_trace
from java_session import JavaSession
from local_model import LocalModel


def self_check_inputs():
    questions = json.loads(os.environ.get(
        "PREFLIGHT_INPUTS", '["Use the multiply tool for 17 times 23.", "Multiply the last result by 2."]'))
    if not isinstance(questions, list) or not 1 <= len(questions) <= 10:
        raise ValueError("PREFLIGHT_INPUTS must contain 1 to 10 text questions")
    if any(not isinstance(q, str) or not q.strip() for q in questions):
        raise ValueError("Each self-check question must be nonempty text")
    return questions


class LocalCase:
    agent_profile_required = False

    def generate_case(self, _context):
        return {
            "case_id": "java-course-preflight",
            "input_type": "text",
            "inputs": [
                {"input_id": f"step-{i}", "payload_type": "text", "payload": question}
                for i, question in enumerate(self_check_inputs(), start=1)
            ],
        }


def main():
    questions = self_check_inputs()
    expected_text = os.environ.get("PREFLIGHT_EXPECTED")
    expected = json.loads(expected_text) if expected_text is not None else None
    if expected is not None and (not isinstance(expected, list) or len(expected) != len(questions)):
        raise ValueError("PREFLIGHT_EXPECTED must have one answer per self-check Input")
    with OtlpTraceReceiver() as receiver:
        run = create_run(
            repo_path="/workspace",
            storage_path=Path("/results"),
            case_provider=LocalCase(),
            max_steps=len(questions),
            judge=False,
            track_files=False,
            save_local=True,
            trace_evidence=receiver.capture,
        )
        try:
            fixture = LocalModel() if os.environ.get("PREFLIGHT_MOCK_MODEL") == "1" else nullcontext()
            with fixture, JavaSession() as agent:
                while (case_input := run.get_input(full=True)) is not None:
                    with receiver.step() as settings:
                        output = agent.ask(case_input.payload, settings)
                    run.submit(output)
                    check_trace(run.history[-1])
                    if expected is not None and output != expected[len(run.history) - 1]:
                        raise RuntimeError("Self-check answer differs from PREFLIGHT_EXPECTED")
            print(f"Preflight: execution PASS; {len(run.history)} Inputs in one Java session")
        finally:
            if run.state in {"ready", "input_delivered"}:
                run.cancel()


if __name__ == "__main__":
    main()
