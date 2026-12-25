"""Version order from sync-protocol 6.1."""


def compare_versions(a_at: int, a_by: str, b_at: int, b_by: str) -> int:
    """Positive when (a_at, a_by) is the newer version, negative when older, 0 when equal.

    ``updated_by`` is compared as UTF-8 bytes so both platforms agree.
    """
    a = (a_at, a_by.encode())
    b = (b_at, b_by.encode())
    return (a > b) - (a < b)
