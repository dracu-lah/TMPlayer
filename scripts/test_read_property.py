"""scripts/read-property.py against java.util.Properties' rules, with made up values."""

import importlib.util
import pathlib
import unittest

spec = importlib.util.spec_from_file_location("read_property", pathlib.Path(__file__).with_name("read-property.py"))
read_property = importlib.util.module_from_spec(spec)
spec.loader.exec_module(read_property)

FILE = r"""# a comment
! another
storeFile=release.keystore
  storePassword = made up
keyAlias:alias
keyPassword a\=b\\c\tdA\ 
long=one \
    two
ends=in\\
empty=
"""


class ReadPropertyTest(unittest.TestCase):
    def test_reads_as_gradle_does(self):
        self.assertEqual(
            {
                "storeFile": "release.keystore",
                "storePassword": "made up",
                "keyAlias": "alias",
                "keyPassword": "a=b\\c\tdA ",
                "long": "one two",
                "ends": "in\\",
                "empty": "",
            },
            read_property.parse(FILE),
        )

    def test_garbage_does_not_raise(self):
        for text in ("\\", "=", "a=\\u12", "a=\\", "\x00\xff", "a\r\nb\rc\\"):
            read_property.parse(text)


if __name__ == "__main__":
    unittest.main()
