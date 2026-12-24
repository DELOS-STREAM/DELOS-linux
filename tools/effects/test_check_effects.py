#!/usr/bin/env python3
"""Tests of check_effects.py: python3 -m unittest discover -s tools/effects"""
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_effects as effects  # noqa: E402


class CheckEffectsTest(unittest.TestCase):
    def test_comments_and_imports_do_not_count(self):
        text = "import a.dropShadow(\n/* x.blur( \n */\nval a = b.blur(3) // .blur(\n"
        hits = [number for number, line in effects.code_lines(text) if ".blur(" in line or "dropShadow(" in line]
        self.assertEqual([4], hits)

    @staticmethod
    def found(text):
        return list(effects.hits(text))

    def test_an_endless_loop_counts_whether_it_is_on_one_line_or_several(self):
        self.assertEqual([("endless animation", 1)], self.found("while (true) withFrameNanos { now = it }"))
        self.assertEqual([("endless animation", 2)], self.found("// waits\nwhile (isActive) {\n    delay(pause)\n    // glide\n    scroll.animateScrollTo(1)\n}"))
        # A loop that only polls, and an animation after a loop that has ended, are no endless animation
        self.assertEqual([], self.found("while (true) { read(); delay(250) }\nx.animateTo(1f)"))

    def test_a_focus_holders_blur_is_no_effect(self):
        self.assertEqual([], self.found("focus.blur(id)\nring.blur(key)"))
        self.assertEqual([("blur", 1)], self.found("Modifier.blur(16.px)"))

    def test_a_texts_shadow_is_told_from_a_boxs(self):
        self.assertEqual([("text shadow", 1)], self.found("shadow = Shadow(color, Offset(0f, 2f), 8f)"))
        self.assertEqual([("shadow", 1)], self.found("DropShadowPainter(shape, Shadow(radius = 4.dp))"))

    def test_new_grown_shrunk_and_gone_effects_are_problems(self):
        found = {("New.kt", "blur"): [3], ("Same.kt", "blur"): [1, 2], ("More.kt", "glass"): [1, 9], ("Less.kt", "glass"): [4]}
        ledger = {("Same.kt", "blur"): 2, ("More.kt", "glass"): 1, ("Less.kt", "glass"): 2, ("Gone.kt", "shadow"): 1}
        problems = effects.compare(found, ledger)
        self.assertEqual(["Gone.kt", "Less.kt", "More.kt", "New.kt"], sorted(problem.split(":")[0] for problem in problems))

    def test_a_line_needs_a_decision_and_a_reason(self):
        with tempfile.NamedTemporaryFile("w", suffix=".txt", delete=False) as file:
            file.write("# note\nA.kt | blur | 1 | off: TvLook\nB.kt | blur | 1 | maybe: later\nC.kt | blur | 1 | off:\nD.kt | blur\n")
        entries, errors = effects.read_ledger(file.name)
        os.unlink(file.name)
        self.assertEqual(3, len(errors))
        self.assertEqual(1, entries["A.kt", "blur"])


if __name__ == "__main__":
    unittest.main()
