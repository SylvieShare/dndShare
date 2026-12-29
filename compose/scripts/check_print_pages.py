"""Check the real Chromium PDF emitted by --print-layout. Uses Poppler from PATH."""
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def pages(path):
    info = subprocess.check_output(["pdfinfo", str(path)], text=True, encoding="utf-8")
    assert re.search(r"Page size:.*\(A4\)", info), info
    raw = subprocess.check_output(["pdftotext", "-layout", "-enc", "UTF-8", str(path), "-"])
    result = raw.decode("utf-8").rstrip("\f").split("\f")
    assert len(result) == int(re.search(r"Pages:\s+(\d+)", info)[1])
    for number, page in enumerate(result, 1):
        content = page.strip().splitlines()
        assert len(content) >= 2, (path, number, "empty page")
        assert "".join(content[-1].split()) == f"{number}/{len(result)}", (path, number, content[-1])
    boxes = ET.fromstring(subprocess.check_output(["pdftotext","-bbox","-enc","UTF-8",str(path),"-"]))
    sheets = boxes.findall(".//{*}page")
    assert len(sheets) == len(result), (path, "missing page bounds")
    for index, paper in enumerate(sheets, 1):
        width, height = float(paper.get("width")), float(paper.get("height"))
        words = paper.findall(".//{*}word")
        assert words, (path, index, "missing text")
        for word in words:
            x1,y1,x2,y2 = (float(word.get(k)) for k in ("xMin","yMin","xMax","yMax"))
            assert 0<=x1<=x2<=width and 0<=y1<=y2<=height, (path,index,word.text,word.attrib)
    print(path.name, len(result), "A4 pages")
    return result


def verify(directory):
    normal = pages(directory / "hero.pdf")
    assert len(normal)==2, "short fixture should fit the summary and one additional sheet"
    assert "Аделина" in normal[0] and "Атака заклинанием" in "".join(normal)
    assert "Вечерние вести" in "".join(pages(directory / "night.pdf"))
    assert "Киберимпланты" in "".join(pages(directory / "runner.pdf"))
    stress = pages(directory / "long.pdf")
    text = "".join(stress)
    for prefix, total in (("ROW", 110), ("GEAR", 70), ("BOW", 36)):
        actual = re.findall(prefix + r"\d{3}", text)
        assert sorted(actual) == [f"{prefix}{n:03}" for n in range(total)], (prefix, actual)
    assert "BOW000" in stress[0] and "BOW005" in stress[1]
    assert "ENDNOTES" in stress[-1]
    for page in stress:
        if re.search(r"ROW\d{3}", page):
            assert "Что известно" in page, "table continuation lost its heading"


if __name__ == "__main__":
    verify(Path(sys.argv[1] if len(sys.argv)>1 else "build/smoke/print-layout"))
