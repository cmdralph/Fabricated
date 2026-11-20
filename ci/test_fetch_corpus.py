import hashlib
import io
import importlib.util
import os
import tempfile
import unittest
from pathlib import Path
from unittest import mock

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("fetch_corpus", HERE / "fetch-corpus.py")
fetch_corpus = importlib.util.module_from_spec(spec)
spec.loader.exec_module(fetch_corpus)


class DownloadTest(unittest.TestCase):
    def test_a_file_that_fails_its_sha512_is_not_kept_in_the_cache(self):
        url = fetch_corpus.CDN + "data/AbCdEfGh/versions/12345678/mod.jar"
        self.assertTrue(fetch_corpus.IMMUTABLE.match(url), url)
        version = {"files": [{"primary": True, "url": url, "filename": "mod.jar",
                              "hashes": {"sha512": hashlib.sha512(b"the real jar").hexdigest()}}]}
        with tempfile.TemporaryDirectory() as cache, tempfile.TemporaryDirectory() as out, \
                mock.patch.dict(os.environ, {"MODRINTH_CACHE": cache}), \
                mock.patch.object(fetch_corpus, "fetch", return_value=b"a damaged jar"):
            with self.assertRaises(ValueError):
                fetch_corpus.download(version, out)
            self.assertEqual([], os.listdir(cache))
            self.assertEqual([], os.listdir(out))

    def test_a_file_that_passes_stays_cached(self):
        url = fetch_corpus.CDN + "data/AbCdEfGh/versions/12345678/mod.jar"
        version = {"files": [{"primary": True, "url": url, "filename": "mod.jar",
                              "hashes": {"sha512": hashlib.sha512(b"the real jar").hexdigest()}}]}
        with tempfile.TemporaryDirectory() as cache, tempfile.TemporaryDirectory() as out, \
                mock.patch.dict(os.environ, {"MODRINTH_CACHE": cache}), \
                mock.patch.object(fetch_corpus, "fetch", return_value=b"the real jar"):
            self.assertEqual("mod.jar", fetch_corpus.download(version, out))
            self.assertEqual(1, len(os.listdir(cache)))


class ResolveTest(unittest.TestCase):
    """Dependents asking for different builds of one project get the one published last (CORPUS-127)."""

    @staticmethod
    def build(project, version_id, published, dependencies=()):
        return {"project_id": project, "id": version_id, "version_number": version_id, "date_published": published,
                "dependencies": [{"project_id": p, "version_id": v, "dependency_type": "required"} for p, v in dependencies]}

    def resolved(self, roots, builds, newest):
        def pinned(entry, mc, loader):
            return builds[entry.split("@", 1)[1]]
        with mock.patch.object(fetch_corpus, "pinned", side_effect=pinned), \
                mock.patch.object(fetch_corpus, "newest", side_effect=lambda project, mc, loader: newest[project]):
            return [(label, version["id"]) for label, version in fetch_corpus.resolve(roots, "1.19.2", "fabric")]

    def test_the_build_published_last_a_dependent_asks_for_is_taken_over_the_one_found_first(self):
        # Better Desert Temples names YUNG's API 3.8.8; Better Mineshafts names none, so asks for the newest, 3.8.10; 3.8.8
        # needs a library 3.8.10 doesn't.
        builds = {"api388": self.build("api", "api388", "2023-03-03T00:00:00Z", [("old-lib", "lib1")]),
                  "api3810": self.build("api", "api3810", "2023-11-17T00:00:00Z"),
                  "lib1": self.build("old-lib", "lib1", "2022-01-01T00:00:00Z")}
        newest = {"temples": self.build("temples", "temples1", "2023-03-03T00:00:00Z", [("api", "api388")]),
                  "mineshafts": self.build("mineshafts", "mineshafts1", "2023-11-17T00:00:00Z", [("api", None)]),
                  "api": builds["api3810"]}
        with mock.patch("sys.stderr", new_callable=io.StringIO) as notes:
            self.assertEqual([("temples", "temples1"), ("mineshafts", "mineshafts1"), ("api", "api3810")],
                             self.resolved(["temples", "mineshafts"], builds, newest))
        self.assertIn("note: api: api3810, which a dependent asks for, in place of api388, the build found first", notes.getvalue())

    def test_a_named_build_older_than_the_one_found_first_changes_nothing(self):
        builds = {"api388": self.build("api", "api388", "2023-03-03T00:00:00Z"),
                  "api3810": self.build("api", "api3810", "2023-11-17T00:00:00Z")}
        newest = {"mineshafts": self.build("mineshafts", "mineshafts1", "2023-11-17T00:00:00Z", [("api", "api3810")]),
                  "temples": self.build("temples", "temples1", "2023-03-03T00:00:00Z", [("api", "api388")])}
        self.assertEqual([("mineshafts", "mineshafts1"), ("temples", "temples1"), ("api", "api3810")],
                         self.resolved(["mineshafts", "temples"], builds, newest))


class PinTest(unittest.TestCase):
    """A pinned build stays where a dependent asks for another; a date that isn't a string changes nothing (CORPUS-127)."""

    def test_a_pinned_build_stays_where_a_dependent_asks_for_another(self):
        build = ResolveTest.build
        builds = {"sodPin": build("sodium", "sodPin", "2023-01-01T00:00:00Z"),
                  "irisPin": build("iris", "irisPin", "2023-01-01T00:00:00Z", [("sodium", None)])}
        newest = {"sodium": build("sodium", "sodNew", "2024-01-01T00:00:00Z")}
        with mock.patch("sys.stderr", new_callable=io.StringIO) as notes:
            self.assertEqual([("sodium", "sodPin"), ("iris", "irisPin")],
                             ResolveTest().resolved(["sodium@sodPin", "iris@irisPin"], builds, newest))
        self.assertIn("keeping the pinned sodPin", notes.getvalue())

    def test_a_date_that_isnt_a_string_changes_nothing(self):
        build = ResolveTest.build
        builds = {"api1": build("api", "api1", None)}
        newest = {"a": build("a", "a1", "2023-01-01T00:00:00Z", [("api", "api1")]),
                  "b": build("b", "b1", "2023-01-01T00:00:00Z", [("api", None)]), "api": build("api", "api2", 20240101)}
        self.assertEqual([("a", "a1"), ("b", "b1"), ("api", "api1")], ResolveTest().resolved(["a", "b"], builds, newest))


if __name__ == "__main__":
    unittest.main()
