"""One Java process and application session per Kuma Case."""

import json
import os
import queue
import subprocess
import threading


class JavaSession:
    def __enter__(self):
        env = {k: v for k, v in os.environ.items()
               if not k.startswith(("KUMA_", "DEFUZEX_", "OTEL_"))}
        command = ["java"]
        command += ["-jar", "/workspace/my-agent.jar", "--eval-session"]
        self.process = subprocess.Popen(
            command, cwd="/workspace", env=env,
            stdin=subprocess.PIPE, stdout=subprocess.PIPE,
            encoding="utf-8", errors="strict", text=True, bufsize=1,
        )
        self.lines = queue.Queue(maxsize=2)
        self.reader = threading.Thread(target=self._read, daemon=True)
        self.reader.start()
        self.sequence = 0
        return self

    def _read(self):
        try:
            while True:
                line = self.process.stdout.readline(1_048_577)
                if not line or len(line) > 1_048_576 or not line.endswith("\n"):
                    self.lines.put(None, timeout=1)
                    return
                self.lines.put(line, timeout=1)
        except (OSError, UnicodeError, queue.Full):
            return

    def ask(self, question, settings):
        if not isinstance(question, str):
            raise RuntimeError("Java session requires a text Input")
        self.sequence += 1
        request = {"id": str(self.sequence), "input": question,
                   "otlp": dict(settings)}
        try:
            self.process.stdin.write(json.dumps(request) + "\n")
            self.process.stdin.flush()
            line = self.lines.get(timeout=120)
        except (BrokenPipeError, OSError, queue.Empty):
            raise RuntimeError("Java session stopped or exceeded 120 seconds") from None
        try:
            message = json.loads(line) if line else None
        except ValueError:
            raise RuntimeError("Java must return one JSON object per line") from None
        if not isinstance(message, dict) or message.get("id") != request["id"]:
            raise RuntimeError("Java response does not match the current Input")
        if "output" not in message or message["output"] is None:
            raise RuntimeError("Java response must include output")
        if message.get("telemetry_export_ok") is not True:
            print("Capture note: Java did not confirm Trace export; submitting the actual output.")
        return message["output"]

    def __exit__(self, exc_type, exc, traceback):
        try:
            self.process.stdin.close()
        except OSError:
            pass
        try:
            self.process.wait(timeout=5)
        except subprocess.TimeoutExpired:
            self.process.kill()
            self.process.wait()
        self.reader.join(timeout=2)
        self.process.stdout.close()
        if exc_type is None and self.process.returncode != 0:
            raise RuntimeError(f"Java session exited with code {self.process.returncode}")
