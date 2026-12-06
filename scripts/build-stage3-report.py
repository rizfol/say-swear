"""Build stage3-report.pdf from the maintained Stage 3 report and evidence links."""

import importlib.util
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]


def main():
    spec = importlib.util.spec_from_file_location("report_layout", ROOT / "scripts/build-stage2-report.py")
    layout = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(layout)

    def page_labels(canvas, doc):
        width, height = canvas._pagesize
        canvas.saveState()
        canvas.setFont("Vera", 7.4)
        canvas.setFillColor(layout.MUTED)
        canvas.drawString(layout.MARGIN, height - 23, "SAY SWEAR  /  STAGE 3 TESTING AND VALIDATION")
        canvas.drawString(layout.MARGIN, 25, "EECS 3311  |  FALL 2026")
        canvas.drawRightString(width - layout.MARGIN, 25, str(doc.page))
        canvas.restoreState()

    layout.build(ROOT / "stage3-report.pdf", source=ROOT / "docs/stage3-report.md",
                 title="Say Swear - Stage 3 Testing and Validation", subject="EECS 3311 Fall 2026",
                 decorate_page=page_labels, separate_sections=False)


if __name__ == "__main__":
    main()
