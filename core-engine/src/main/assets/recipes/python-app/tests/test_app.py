import unittest

from app import render


class RenderTest(unittest.TestCase):
    def test_escapes_html(self):
        self.assertEqual(render("<b>&"), "<p>Hello, &lt;b&gt;&amp;!</p>")

    def test_plain(self):
        self.assertEqual(render("world"), "<p>Hello, world!</p>")


if __name__ == "__main__":
    unittest.main()
