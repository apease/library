from library_desktop.data import LibrarySettings, Location, SettingsStore


def test_defaults_to_home(tmp_path):
    assert SettingsStore(tmp_path / "s.json").load() == LibrarySettings()


def test_default_location_persists_and_requires_detail(tmp_path):
    path = tmp_path / "cfg" / "settings.json"
    store = SettingsStore(path)
    assert store.set_default_location(Location.RANCH, None)
    assert SettingsStore(path).load().default_location is Location.RANCH
    assert not store.set_default_location(Location.OTHER, " ")
    assert store.load().default_location is Location.RANCH
    assert store.set_default_location(Location.OTHER, " Storage unit ")
    assert SettingsStore(path).load() == LibrarySettings(Location.OTHER, "Storage unit")
    assert store.set_default_location(Location.WORK, None)
    assert store.load() == LibrarySettings(Location.WORK, None)


def test_device_id_is_stable_and_survives_other_writes(tmp_path):
    store = SettingsStore(tmp_path / "s.json")
    device_id = store.device_id()
    store.set_default_location(Location.WORK, None)
    assert SettingsStore(tmp_path / "s.json").device_id() == device_id


def test_corrupt_or_inconsistent_file_falls_back(tmp_path):
    path = tmp_path / "s.json"
    path.write_text("{not json")
    assert SettingsStore(path).load() == LibrarySettings()
    path.write_text('{"default_location": "loaned"}')
    assert SettingsStore(path).load() == LibrarySettings()
    path.write_text('{"default_location": "garage"}')
    assert SettingsStore(path).load() == LibrarySettings()


def test_api_key(tmp_path):
    store = SettingsStore(tmp_path / "s.json")
    store.set_google_books_api_key(" abc ")
    assert store.load().google_books_api_key == "abc"
    store.set_google_books_api_key("")
    assert store.load().google_books_api_key is None


def test_default_room_is_kept_only_where_it_belongs(tmp_path):
    store = SettingsStore(tmp_path / "s.json")
    assert store.set_default_location(Location.HOME, None, "bedroom")
    assert store.load().default_sub_location == "bedroom"
    assert not store.set_default_location(Location.WORK, None, "bedroom")
    assert store.load().default_sub_location == "bedroom"
    assert store.set_default_location(Location.LOANED, "Alice", None)
    assert (store.load().default_location_detail, store.load().default_sub_location) == ("Alice", None)
    assert store.set_default_location(Location.HOME, "stale detail", "office")
    assert store.load() == LibrarySettings(Location.HOME, None, default_sub_location="office")
    (tmp_path / "s.json").write_text('{"default_location": "work", "default_sub_location": "bedroom"}')
    assert store.load().default_sub_location is None
