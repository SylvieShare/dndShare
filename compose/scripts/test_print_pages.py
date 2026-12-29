import unittest
from pathlib import Path
from unittest.mock import patch

from check_print_pages import pages, verify


class PrintChecks(unittest.TestCase):
    def read(self, text="Заголовок\n1 / 1", edge=512):
        boxes=(f'<html xmlns="urn:x"><page width="595" height="842">'
               f'<word xMin="30" xMax="{edge}" yMin="50" yMax="65">Заголовок</word>'
               '</page></html>').encode()
        with patch("check_print_pages.subprocess.check_output", side_effect=[
            "Pages: 1\nPage size: 595 x 842 pts (A4)", text.encode(), boxes
        ]):
            return pages(Path("sample.pdf"))

    def test_paper_and_number(self):
        self.assertEqual(self.read(), ["Заголовок\n1 / 1"])
        for text in ("1/1", "Заголовок\n2/1", "Заголовок\n1/1\fОтрывок"):
            with self.assertRaises(AssertionError):
                self.read(text)
        with self.assertRaises(AssertionError):
            self.read(edge=610)

    def test_stress_sheet_counts_and_repeated_table_header(self):
        def sample(path):
            if path.stem=="hero":
                return ["Аделина", "Атака заклинанием"]
            if path.stem!="long":
                return ["Киберимпланты Вечерние вести"]
            return stress

        def rows(prefix, count):
            return [f"{prefix}{i:03}" for i in range(count)]

        attacks=rows("BOW",36)
        stress=[" ".join(attacks[:5])," ".join(attacks[5:]+rows("GEAR",70)),
                "Что известно "+" ".join(rows("ROW",110))+" ENDNOTES"]
        with patch("check_print_pages.pages", side_effect=sample):
            verify(Path("."))
            original=stress[-1]
            for bad in (original.replace("ROW012","ROW013"),original.replace("Что известно",""),
                        original.replace("ENDNOTES","")):
                stress[-1]=bad
                with self.assertRaises(AssertionError):
                    verify(Path("."))


if __name__=="__main__":
    unittest.main()
