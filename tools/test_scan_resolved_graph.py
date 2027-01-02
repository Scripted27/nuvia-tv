import unittest
from scan_resolved_graph import parse_graph

class ResolvedGraphTest(unittest.TestCase):
    def test_selects_resolved_and_ignores_constraints(self):
        text = '''+--- a:b:1 -> 2
|    \\--- a:c:3 (*)
+--- a:d:{strictly 4} -> 4 (c)
+--- project :core
\\--- a:b:1 -> 2 (*)'''
        self.assertEqual(parse_graph(text), {("a:b", "2"), ("a:c", "3")})
    def test_empty_incomplete_and_dynamic_fail_closed(self):
        for text in ('', '+--- a:b:1 FAILED', '+--- a:b:1 (n)', '+--- a:b:1.+'):
            with self.subTest(text=text):
                with self.assertRaises(ValueError): parse_graph(text)

if __name__ == "__main__":
    unittest.main()
