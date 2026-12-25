import json
from pathlib import Path

import pytest

SPEC = Path(__file__).resolve().parents[2] / "spec"


def load_vectors(name: str) -> dict:
    return json.loads((SPEC / "test-vectors" / f"{name}.json").read_text(encoding="ascii"))


@pytest.fixture
def spec_dir() -> Path:
    return SPEC
