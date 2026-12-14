"""Check contributor guidance against the checked-out sources, without network access."""

from pathlib import Path
import re
import shlex
import unittest
from urllib.parse import unquote, urlsplit


ROOT = Path(__file__).resolve().parents[2]
GUIDES = ROOT / "docs/development"


def local_links(text):
    """Resolve the inline and reference-style links used in the guides."""
    references = dict(re.findall(r"^\[([^\]\n]+)\]: +(\S+)", text, re.MULTILINE))
    for label, key in re.findall(r"\[([^\]\n]+)\]\[([^\]\n]*)\]", text):
        if (key or label) not in references:
            raise AssertionError(f"Undefined reference [{label}][{key}]")
    for link in [*references.values(), *re.findall(r"\]\(([^)\s]+)\)", text)]:
        url = urlsplit(link)
        if not url.scheme and not url.netloc:
            yield url


class DevelopmentDocsTest(unittest.TestCase):
    """Protect the entry points, examples and package summaries used by contributors."""

    def test_shared_instructions(self):
        """Keep Claude's entry point linked to the shared instructions."""
        self.assertEqual((ROOT / "CLAUDE.md").read_text(encoding="utf-8").strip(), "@AGENTS.md")

    def test_local_links(self):
        """Check files, directories and simple Markdown heading anchors."""
        documents = [
            ROOT / "AGENTS.md", ROOT / "README.md", ROOT / ".github/scripts/README.md",
            ROOT / ".agents/skills/animatedarchitecture-testing/SKILL.md", *GUIDES.glob("*.md"),
        ]
        for document in documents:
            with self.subTest(document=document.relative_to(ROOT)):
                for url in local_links(document.read_text(encoding="utf-8")):
                    with self.subTest(link=url.geturl()):
                        target = (document.parent / unquote(url.path)).resolve() if url.path else document
                        self.assertTrue(target.is_relative_to(ROOT), "Link leaves the repository")
                        self.assertTrue(target.exists(), f"Missing {target}")
                        if url.fragment and target.suffix == ".md":
                            headings = re.findall(r"^#+ +(.+)$", target.read_text(encoding="utf-8"), re.MULTILINE)
                            anchors = {re.sub(r"[^\w -]", "", h.lower()).replace(" ", "-") for h in headings}
                            self.assertIn(unquote(url.fragment), anchors)

    def test_maven_examples(self):
        """Surefire can succeed without a match, so check each selector in its target module."""
        guide = (GUIDES / "testing.md").read_text(encoding="utf-8")
        commands = re.findall(r"^mvn .*$", guide, re.MULTILINE)
        self.assertTrue(commands, "Expected focused Maven commands in testing.md")
        for command in commands:
            with self.subTest(command=command):
                args = shlex.split(command)
                module = (ROOT / args[args.index("-pl") + 1]).resolve()
                self.assertTrue(module.is_relative_to(ROOT))
                self.assertTrue((module / "pom.xml").is_file(), f"Unknown module {module}")
                tests = {test.stem for test in (module / "src/test/java").rglob("*Test.java")}
                selections = [arg.removeprefix("-Dtest=") for arg in args if arg.startswith("-Dtest=")]
                self.assertTrue(selections, "Expected a Surefire test selector")
                for selection in selections:
                    for name in selection.split(","):
                        self.assertIn(name, tests, f"Unknown test {name} in {module.name}")

    def test_production_packages_have_summaries(self):
        """Checkstyle requires package-info.java. Production packages also need a description."""
        for source in ROOT.glob("**/src/main/java"):
            if "target" in source.relative_to(ROOT).parts:
                continue
            packages = {path.parent for path in source.rglob("*.java") if path.name != "module-info.java"}
            for package in sorted(packages):
                with self.subTest(package=package.relative_to(ROOT)):
                    summary = package / "package-info.java"
                    self.assertTrue(summary.is_file(), f"Missing {summary}")
                    self.assertRegex(summary.read_text(encoding="utf-8"), r"/\*\*[\s*]*\w", "Missing package Javadoc")
