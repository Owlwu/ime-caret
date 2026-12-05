import hashlib
import importlib.util
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

module = Path(__file__).resolve().parents[1] / "rime" / "configure.py"
spec = importlib.util.spec_from_file_location("configure_rime", module)
rime = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rime)


class PatchTests(unittest.TestCase):
    def test_install_migrates_and_uninstall_preserves_later_edits(self):
        with tempfile.TemporaryDirectory() as parent:
            directory = Path(parent)
            path = directory / "rime_ice.custom.yaml"
            (directory / "rime_ice.schema.yaml").touch()
            original = (
                '\ufeff# 用户配置\r\npatch:\r\n'
                '  "engine/filters/@before 0": "lua_filter@*ime_state"\r\n'
                '  "menu/page_size": 7\r\n'
            ).encode("utf-8")
            path.write_bytes(original)
            rime.configure(directory, "rime_ice", True)
            patched = path.read_bytes()
            self.assertNotIn(b"lua_filter@*ime_state", patched)
            self.assertIn(b"lua_processor@*ime_caret", patched)
            self.assertTrue(patched.startswith(b"\xef\xbb\xbf"))
            self.assertNotIn(b"\n", patched.replace(b"\r\n", b""))
            with path.open("ab") as handle:
                handle.write(b'  "menu/extra": 9\r\n')
            edited = path.read_bytes()
            rime.configure(directory, "rime_ice", True)
            self.assertEqual(path.read_bytes(), edited)

            (directory / "ime-caret.state").write_bytes(b"ascii=1\n")
            rime.configure(directory, "rime_ice", False)
            self.assertNotIn(b"lua_processor@*ime_caret", path.read_bytes())
            self.assertIn(b'"menu/extra": 9\r\n', path.read_bytes())
            self.assertEqual((directory / "rime_ice.custom.yaml.ime-caret.bak").read_bytes(), original)
            self.assertFalse((directory / "lua" / "ime_caret.lua").exists())
            self.assertFalse((directory / "ime-caret.state").exists())

    def test_uninstall_legacy_hook_without_backup(self):
        text = 'patch:\n  "engine/filters/@before 0": "lua_filter@*ime_state"\n'
        self.assertEqual(rime.update_config(text, False), "patch: {}\n")

    def test_empty_patch_with_comment(self):
        text = "patch: {} # custom settings\n"
        installed = rime.update_config(text, True)
        self.assertEqual(rime.update_config(installed, True), installed)
        self.assertEqual(rime.update_config(installed, False), text)

    def test_refuses_conflicting_processor_slot(self):
        text = 'patch:\n  "engine/processors/@before 0": "lua_processor@*my_hook"\n'
        with self.assertRaises(ValueError):
            rime.update_config(text, True)

    def test_does_not_remove_a_different_processor_with_a_similar_name(self):
        text = 'patch:\n  "engine/processors/@before 0": lua_processor@*ime_caret#other\n'
        self.assertEqual(rime.update_config(text, False), text)

    def test_refuses_flow_mapping(self):
        for text in ('patch: {key: value}\n', '{patch: {}}\n'):
            with self.subTest(text=text), self.assertRaises(ValueError):
                rime.update_config(text, True)

    def test_replaces_a_shipped_revision_but_leaves_a_modified_script(self):
        original = b"-- previous reporter\n"
        digest = hashlib.sha256(original).hexdigest()
        with tempfile.TemporaryDirectory() as parent, patch.object(rime, "SHIPPED_REPORTERS", {digest}):
            directory = Path(parent)
            (directory / "rime_ice.schema.yaml").touch()
            (directory / "lua").mkdir()
            reporter = directory / "lua" / "ime_caret.lua"
            reporter.write_bytes(b"-- previous reporter\r\n")
            rime.configure(directory, "rime_ice", True)
            self.assertEqual(reporter.read_bytes(), (module.parent / "lua" / reporter.name).read_bytes())
            reporter.write_bytes(original + b"-- user modification\n")
            with self.assertRaises(ValueError):
                rime.configure(directory, "rime_ice", True)
            self.assertEqual(reporter.read_bytes(), original + b"-- user modification\n")

    def test_keeps_reporter_if_another_schema_uses_it(self):
        with tempfile.TemporaryDirectory() as parent:
            directory = Path(parent)
            for schema in ("rime_ice", "rime_ice_alt"):
                (directory / f"{schema}.schema.yaml").touch()
                rime.configure(directory, schema, True)
            rime.configure(directory, "rime_ice", False)
            self.assertTrue((directory / "lua" / "ime_caret.lua").exists())
            rime.configure(directory, "rime_ice_alt", False)
            self.assertFalse((directory / "lua" / "ime_caret.lua").exists())


if __name__ == "__main__":
    unittest.main()
