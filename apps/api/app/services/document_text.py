"""Plain text out of an uploaded knowledge document.

The route reads PDFs itself (pypdf). This module tells the formats apart and
covers the ones that need no extra dependency: plain text and Markdown, Word
(.docx) and HTML. Whatever the format, the result is text whose paragraphs are
separated by a blank line, which is what the chunker in ``knowledge`` splits on.
"""

import codecs
import re
import zipfile
from html.parser import HTMLParser
from io import BytesIO
from pathlib import PurePath
from xml.etree import ElementTree


# Text of one document. Every chunk is embedded on upload and every vector of
# the agent is loaded to answer a message, so a text dump of many megabytes
# would be paid for on each reply.
MAX_TEXT_CHARS = 400_000
# word/document.xml once inflated; zipfile never reads past the declared size.
MAX_DOCX_XML_BYTES = 50 * 1024 * 1024

ALLOWED_FORMATS = "PDF, Word (.docx), text, Markdown and HTML"

_BY_SUFFIX = {
    ".pdf": "pdf",
    ".docx": "docx",
    ".txt": "text",
    ".md": "text",
    ".markdown": "text",
    ".html": "html",
    ".htm": "html",
}
_BY_MIME = {
    "application/pdf": "pdf",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document": "docx",
    "text/plain": "text",
    "text/markdown": "text",
    "text/x-markdown": "text",
    "text/html": "html",
    "application/xhtml+xml": "html",
}

_UNREADABLE = "The file could not be processed. Check that it is not damaged or protected."
_NO_TEXT = "No text was found in the file."


class DocumentError(ValueError):
    """The file was read but gave no usable text. The message is shown to the operator."""


def document_kind(filename: str | None, content_type: str | None) -> str | None:
    """``pdf``, ``docx``, ``text`` or ``html``; None for a format that is not accepted.

    The extension decides, because browsers report Markdown and plain text files
    with whatever the operating system registered for them, often nothing.
    """
    kind = _BY_SUFFIX.get(PurePath(filename or "").suffix.lower())
    if kind:
        return kind
    return _BY_MIME.get((content_type or "").split(";")[0].strip().lower())


def extract_text(kind: str, data: bytes) -> str:
    """Text of a ``docx``, ``text`` or ``html`` document."""
    try:
        if kind == "docx":
            text = _docx_text(data)
        else:
            text = _decode(data)
            if "\x00" in text:
                raise DocumentError("The file is not a text file.")
            if kind == "html":
                text = _html_text(text)
    except (UnicodeDecodeError, RecursionError) as exc:
        raise DocumentError(_UNREADABLE) from exc
    text = text.replace("\r\n", "\n").replace("\r", "\n").strip()
    if not text:
        raise DocumentError(_NO_TEXT)
    return text


def _decode(data: bytes) -> str:
    if data.startswith((codecs.BOM_UTF16_LE, codecs.BOM_UTF16_BE)):
        return data.decode("utf-16")
    try:
        return data.decode("utf-8-sig")
    except UnicodeDecodeError:
        # Text saved by older Windows editors.
        return data.decode("cp1252", errors="replace")


# --- Word -------------------------------------------------------------------

# Properties hold tab stop definitions that share a name with the tab character;
# a text box is stored twice, the second time under Fallback; moveFrom and del
# are text a tracked change removed.
_DOCX_SKIP = {"pPr", "rPr", "Fallback", "moveFrom", "del"}
_DOCX_WRAPPERS = {"body", "sdt", "sdtContent", "ins", "moveTo", "customXml", "smartTag"}


def _local(element: ElementTree.Element) -> str:
    # By local name, so the transitional and the strict namespaces both match.
    return element.tag.rsplit("}", 1)[-1]


def _docx_text(data: bytes) -> str:
    try:
        with zipfile.ZipFile(BytesIO(data)) as archive:
            info = archive.getinfo("word/document.xml")
            if info.file_size > MAX_DOCX_XML_BYTES:
                raise DocumentError(_UNREADABLE)
            root = ElementTree.fromstring(archive.read(info))
    except (zipfile.BadZipFile, KeyError, ElementTree.ParseError, RuntimeError, NotImplementedError) as exc:
        # RuntimeError: an encrypted entry. NotImplementedError: a compression
        # method this build cannot inflate.
        raise DocumentError(_UNREADABLE) from exc
    return "\n\n".join(_docx_blocks(root))


def _docx_blocks(container: ElementTree.Element) -> list[str]:
    blocks: list[str] = []
    for child in container:
        name = _local(child)
        if name == "p":
            parts: list[str] = []
            _docx_inline(child, parts)
            text = "".join(parts).strip()
            if text:
                blocks.append(text)
        elif name == "tbl":
            rows = []
            for row in child:
                if _local(row) != "tr":
                    continue
                cells = [" ".join(_docx_blocks(cell)) for cell in row if _local(cell) == "tc"]
                if any(cells):
                    rows.append(" | ".join(cells))
            if rows:
                blocks.append("\n".join(rows))
        elif name in _DOCX_WRAPPERS:
            blocks.extend(_docx_blocks(child))
    return blocks


def _docx_inline(element: ElementTree.Element, parts: list[str]) -> None:
    for node in element:
        name = _local(node)
        if name in _DOCX_SKIP:
            continue
        if name == "t":
            parts.append(node.text or "")
        elif name == "tab":
            parts.append("\t")
        elif name in ("br", "cr"):
            parts.append("\n")
        else:
            _docx_inline(node, parts)


# --- HTML -------------------------------------------------------------------

_HTML_SKIP = {"script", "style", "noscript", "template", "svg"}
_HTML_BLOCKS = {
    "address", "article", "aside", "blockquote", "dd", "details", "div", "dl", "dt", "fieldset", "figcaption",
    "figure", "footer", "form", "header", "hr", "main", "nav", "ol", "p", "pre", "section", "summary", "table",
    "title", "ul",
}
_HTML_HEADINGS = {"h1": 1, "h2": 2, "h3": 3, "h4": 4, "h5": 5, "h6": 6}


class _HTMLText(HTMLParser):
    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.parts: list[str] = []
        self._skipping = 0
        self._cells = 0

    def handle_starttag(self, tag: str, attrs) -> None:
        if tag in _HTML_SKIP:
            self._skipping += 1
        elif self._skipping:
            return
        elif tag in _HTML_HEADINGS:
            self.parts.append("\n\n" + "#" * _HTML_HEADINGS[tag] + " ")
        elif tag in _HTML_BLOCKS:
            self.parts.append("\n\n")
        elif tag == "br":
            self.parts.append("\n")
        elif tag == "li":
            self.parts.append("\n- ")
        elif tag == "tr":
            self.parts.append("\n")
            self._cells = 0
        elif tag in ("td", "th"):
            if self._cells:
                self.parts.append(" | ")
            self._cells += 1

    def handle_endtag(self, tag: str) -> None:
        if tag in _HTML_SKIP:
            self._skipping = max(0, self._skipping - 1)
        elif not self._skipping and (tag in _HTML_BLOCKS or tag in _HTML_HEADINGS):
            self.parts.append("\n\n")

    def handle_data(self, data: str) -> None:
        if not self._skipping:
            self.parts.append(re.sub(r"\s+", " ", data))


def _html_text(markup: str) -> str:
    parser = _HTMLText()
    parser.feed(markup)
    parser.close()
    text = "".join(parser.parts)
    text = re.sub(r"[ \t]*\n[ \t]*", "\n", text)
    text = re.sub(r"[ \t]{2,}", " ", text)
    return re.sub(r"\n{3,}", "\n\n", text)
