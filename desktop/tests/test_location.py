from library_desktop.data.location import Location


def test_codes_round_trip():
    for loc in Location:
        assert Location.from_code(loc.value) is loc
    assert Location.from_code("garage") is None


def test_loaned_and_other_require_detail():
    assert not Location.LOANED.is_valid_detail(None)
    assert not Location.OTHER.is_valid_detail("  ")
    assert Location.LOANED.is_valid_detail("Alice")
    assert Location.HOME.is_valid_detail(None)
