"""Run KUMA's credential-free installation check."""

import kuma
from kuma.local_quickstart import run_local_quickstart

if __name__ == "__main__":
    result = run_local_quickstart()
    print("KUMA version:", kuma.__version__)
    print("Local check:", "PASS" if result.passed else "FAIL")
    print(f"Score: {result.score}/100")
    print("Reason:", result.reason)
