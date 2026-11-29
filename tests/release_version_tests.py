import importlib.util
import pathlib
import unittest

spec = importlib.util.spec_from_file_location("release_version", pathlib.Path(__file__).resolve().parents[1] / "tools/release-version.py")
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class ReleaseVersionTests(unittest.TestCase):
    def test_first_release_and_repeated_builds(self):
        self.assertEqual(module.choose("1.1.3", "v1.1.2"), ("1.1.3", 1010003))
        self.assertEqual(module.choose("1.1.3", "v1.1.3"), ("1.1.4", 1010004))
        self.assertEqual(module.choose("1.2.0", "v1.1.9"), ("1.2.0", 1020000))

    def test_invalid_versions_fail_instead_of_replacing_releases(self):
        for value in ["latest", "1.1.03", "1.1.10000", "2148.0.0", "1.1.3-rc1"]:
            with self.assertRaises(ValueError):
                module.choose("1.1.3", value)


if __name__ == "__main__":
    unittest.main()
