"""Loopback model fixture used only by the bundled local self-check."""

import json
import os
import re
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class LocalModel:
    def __enter__(self):
        self.saved = {k: os.environ.get(k) for k in ("OPENAI_API_KEY", "OPENAI_BASE_URL")}

        class Handler(BaseHTTPRequestHandler):
            def do_POST(self):
                if self.path != "/v1/chat/completions":
                    self.send_error(404)
                    return
                request = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
                prompt = request["messages"][-1]["content"]
                match = re.search(r"(\d+)\s+(?:times|[xX])\s+(\d+)", prompt)
                followup = re.search(r"Previous result: (\d+).*?last result by (\d+)", prompt, re.S | re.I)
                operands = match or followup
                if not operands:
                    self.send_error(400)
                    return
                left, right = map(int, operands.groups())
                response = {
                    "id": "chatcmpl-local", "object": "chat.completion", "created": 0,
                    "model": request["model"], "choices": [{
                        "index": 0, "finish_reason": "stop",
                        "message": {"role": "assistant",
                                    "content": json.dumps({"left": left, "right": right})},
                    }],
                    "usage": {"prompt_tokens": 12, "completion_tokens": 8, "total_tokens": 20},
                }
                body = json.dumps(response).encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, _format, *_args):
                pass

        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        os.environ["OPENAI_BASE_URL"] = f"http://127.0.0.1:{self.server.server_port}/v1"
        os.environ["OPENAI_API_KEY"] = "local-fixture-placeholder"
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        return self

    def __exit__(self, *_args):
        self.server.shutdown()
        self.thread.join()
        self.server.server_close()
        for key, value in self.saved.items():
            if value is None:
                os.environ.pop(key, None)
            else:
                os.environ[key] = value
