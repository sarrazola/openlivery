import zipfile
from io import BytesIO

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import select

from app.models import KnowledgeChunk, KnowledgeDocument
from app.services import document_text
from app.services import knowledge as knowledge_module
from app.services.document_text import DocumentError, document_kind, extract_text
from tests.conftest import TestingSession

W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
MC = "http://schemas.openxmlformats.org/markup-compatibility/2006"
DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"


def _docx(body: str, namespace: str = W) -> bytes:
    xml = f'<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="{namespace}" xmlns:mc="{MC}"><w:body>{body}</w:body></w:document>'
    buffer = BytesIO()
    with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("[Content_Types].xml", "<Types/>")
        archive.writestr("word/document.xml", xml)
    return buffer.getvalue()


def _p(text: str) -> str:
    return f"<w:p><w:r><w:t>{text}</w:t></w:r></w:p>"


def _setup_agent(client: TestClient) -> str:
    customer = client.post("/api/clients", json={"name": "Docs Co", "is_active": True}).json()
    client.put("/api/providers/openrouter", json={"api_key": "secret"})
    agent = client.post(
        "/api/agents",
        json={"client_id": customer["id"], "provider": "openrouter", "model": "gpt-5", "name": "Doco", "instructions": "", "personality": ""},
    ).json()
    return agent["id"]


async def _fake_embed(base_url, api_key, texts, model="openai/text-embedding-3-small"):
    return [[1.0, 0.0, 0.0] for _ in texts]


@pytest.mark.parametrize(
    "filename, content_type, kind",
    [
        ("prices.pdf", "application/pdf", "pdf"),
        ("Prices.PDF", "", "pdf"),
        ("policies.docx", "application/octet-stream", "docx"),
        ("faq.md", "", "text"),
        ("faq.markdown", "application/octet-stream", "text"),
        ("notes.txt", "text/plain", "text"),
        ("page.html", "text/html", "html"),
        ("page.htm", "", "html"),
        # No usable extension: the declared type decides.
        ("upload", "application/pdf", "pdf"),
        ("upload", "text/markdown; charset=utf-8", "text"),
        ("upload", DOCX_MIME, "docx"),
        # The extension wins over a type the browser guessed.
        ("notes.txt", "application/pdf", "text"),
        ("legacy.doc", "application/msword", None),
        ("sheet.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", None),
        ("photo.png", "image/png", None),
        (None, None, None),
    ],
)
def test_document_kind(filename, content_type, kind):
    assert document_kind(filename, content_type) == kind


def test_text_is_decoded_whatever_the_editor_saved():
    assert extract_text("text", "\ufeffHorario: 9 a 6\r\nSábados cerrado".encode("utf-8")) == "Horario: 9 a 6\nSábados cerrado"
    assert extract_text("text", "Atención al público".encode("cp1252")) == "Atención al público"
    assert extract_text("text", "Envíos a todo el país".encode("utf-16")) == "Envíos a todo el país"


def test_markdown_is_kept_as_written():
    source = "# Returns\n\n- 30 days\n- [Form](https://example.com/returns)\n\n| Plan | Price |\n| --- | --- |\n| Basic | $10 |"
    assert extract_text("text", source.encode()) == source


def test_a_binary_or_empty_file_is_not_text():
    with pytest.raises(DocumentError, match="not a text file"):
        extract_text("text", b"PK\x03\x04\x00\x00binary")
    with pytest.raises(DocumentError, match="No text was found"):
        extract_text("text", b"  \n\n ")
    with pytest.raises(DocumentError, match="No text was found"):
        extract_text("html", b"<html><head><style>p{color:red}</style></head><body><script>var a = 1;</script></body></html>")


def test_docx_paragraphs_tables_and_line_breaks():
    body = (
        _p("Warranty")
        + "<w:p><w:pPr><w:tabs><w:tab w:val=\"left\" w:pos=\"720\"/></w:tabs></w:pPr>"
        + "<w:r><w:rPr><w:b/></w:rPr><w:t xml:space=\"preserve\">Two years </w:t></w:r><w:r><w:t>on parts</w:t><w:br/><w:t>and labor</w:t></w:r></w:p>"
        + "<w:p/>"
        + "<w:tbl><w:tr><w:tc>" + _p("Plan") + "</w:tc><w:tc>" + _p("Price") + "</w:tc></w:tr>"
        + "<w:tr><w:tc>" + _p("Basic") + "</w:tc><w:tc>" + _p("$10") + _p("per month") + "</w:tc></w:tr></w:tbl>"
        + "<w:sdt><w:sdtContent>" + _p("Inside a content control") + "</w:sdtContent></w:sdt>"
    )
    assert extract_text("docx", _docx(body)) == (
        "Warranty\n\nTwo years on parts\nand labor\n\nPlan | Price\nBasic | $10 per month\n\nInside a content control"
    )


def test_docx_skips_removed_text_and_the_second_copy_of_a_text_box():
    body = (
        "<w:p><w:r><w:t>Kept</w:t></w:r>"
        "<w:del><w:r><w:delText>deleted</w:delText></w:r></w:del>"
        "<w:moveFrom><w:r><w:t>moved away</w:t></w:r></w:moveFrom>"
        "<w:ins><w:r><w:t xml:space=\"preserve\"> and added</w:t></w:r></w:ins></w:p>"
        "<w:p><w:r><mc:AlternateContent>"
        "<mc:Choice><w:txbxContent><w:p><w:r><w:t>Boxed</w:t></w:r></w:p></w:txbxContent></mc:Choice>"
        "<mc:Fallback><w:txbxContent><w:p><w:r><w:t>Boxed</w:t></w:r></w:p></w:txbxContent></mc:Fallback>"
        "</mc:AlternateContent></w:r></w:p>"
    )
    assert extract_text("docx", _docx(body)) == "Kept and added\n\nBoxed"


def test_docx_in_the_strict_namespace():
    assert extract_text("docx", _docx(_p("Strict"), "http://purl.oclc.org/ooxml/wordprocessingml/main")) == "Strict"


def test_a_docx_that_cannot_be_read(monkeypatch):
    with pytest.raises(DocumentError, match="could not be processed"):
        extract_text("docx", b"not a zip archive")
    # A zip, but not a Word document.
    buffer = BytesIO()
    with zipfile.ZipFile(buffer, "w") as archive:
        archive.writestr("xl/workbook.xml", "<workbook/>")
    with pytest.raises(DocumentError, match="could not be processed"):
        extract_text("docx", buffer.getvalue())
    with pytest.raises(DocumentError, match="could not be processed"):
        extract_text("docx", _docx("<w:p>"))
    with pytest.raises(DocumentError, match="No text was found"):
        extract_text("docx", _docx("<w:p/>"))
    monkeypatch.setattr(document_text, "MAX_DOCX_XML_BYTES", 50)
    with pytest.raises(DocumentError, match="could not be processed"):
        extract_text("docx", _docx(_p("Larger than the limit once inflated")))


def test_html_keeps_the_text_and_its_structure():
    page = """<!doctype html>
<html><head><title>Clinic &amp; Spa</title><style>body { color: red }</style>
<script>window.tracker = "<p>not text</p>";</script></head>
<body>
  <nav><a href="/">Home</a></nav>
  <h1>Opening   hours</h1>
  <p>Monday to Friday,<br>9 to 6.</p>
  <ul><li>Cleaning</li><li>Whitening &ndash; from $80</li></ul>
  <table><tr><th>Plan</th><th>Price</th></tr><tr><td>Basic</td><td>$10</td></tr></table>
  <noscript>Enable JavaScript</noscript><svg><text>icon</text></svg>
  <div>Call <b>us</b> at 555-0100</div>
</body></html>"""
    assert extract_text("html", page.encode()) == (
        "Clinic & Spa\n\nHome\n\n# Opening hours\n\nMonday to Friday,\n9 to 6.\n\n"
        "- Cleaning\n- Whitening \u2013 from $80\n\nPlan | Price\nBasic | $10\n\nCall us at 555-0100"
    )


def test_upload_markdown_and_word(authenticated_client: TestClient, monkeypatch):
    client = authenticated_client
    agent_id = _setup_agent(client)
    monkeypatch.setattr(knowledge_module, "embed_texts", _fake_embed)

    markdown = client.post(f"/api/agents/{agent_id}/documents", files={"file": ("faq.md", "# FAQ\n\nWe open at nine.".encode(), "")})
    assert markdown.status_code == 201, markdown.text
    assert markdown.json()["status"] == "processed"
    assert markdown.json()["filename"] == "faq.md"
    assert markdown.json()["character_count"] == len("# FAQ\n\nWe open at nine.")
    assert markdown.json()["chunk_count"] == 1

    word = client.post(f"/api/agents/{agent_id}/documents", files={"file": ("policies.docx", _docx(_p("Returns within 30 days.")), DOCX_MIME)})
    assert word.status_code == 201, word.text
    assert word.json()["status"] == "processed"
    assert word.json()["chunk_count"] == 1

    page = client.post(f"/api/agents/{agent_id}/documents", files={"file": ("about.html", b"<h1>About</h1><p>Family business.</p>", "text/html")})
    assert page.status_code == 201, page.text

    with TestingSession() as db:
        texts = {doc.filename: doc.extracted_text for doc in db.scalars(select(KnowledgeDocument)).all()}
        assert len(db.scalars(select(KnowledgeChunk)).all()) == 3
    assert texts == {
        "faq.md": "# FAQ\n\nWe open at nine.",
        "policies.docx": "Returns within 30 days.",
        "about.html": "# About\n\nFamily business.",
    }


def test_upload_rejects_other_formats(authenticated_client: TestClient):
    client = authenticated_client
    agent_id = _setup_agent(client)
    for name, mime in (("legacy.doc", "application/msword"), ("prices.xlsx", "application/octet-stream"), ("photo.png", "image/png")):
        response = client.post(f"/api/agents/{agent_id}/documents", files={"file": (name, b"data", mime)})
        assert response.status_code == 400, name
        assert response.json()["detail"] == "Only PDF, Word (.docx), text, Markdown and HTML files are allowed"
    assert client.get(f"/api/agents/{agent_id}/documents").json() == []


def test_upload_keeps_an_unreadable_file_as_an_error(authenticated_client: TestClient):
    client = authenticated_client
    agent_id = _setup_agent(client)
    response = client.post(f"/api/agents/{agent_id}/documents", files={"file": ("broken.docx", b"not a zip archive", DOCX_MIME)})
    assert response.status_code == 201, response.text
    assert response.json()["status"] == "error"
    assert response.json()["error_message"] == "The file could not be processed. Check that it is not damaged or protected."
    assert response.json()["chunk_count"] == 0


def test_upload_refuses_more_text_than_one_document_may_hold(authenticated_client: TestClient, monkeypatch):
    client = authenticated_client
    agent_id = _setup_agent(client)
    monkeypatch.setattr("app.routers.agents.MAX_TEXT_CHARS", 20)
    response = client.post(f"/api/agents/{agent_id}/documents", files={"file": ("long.txt", b"x" * 21, "text/plain")})
    assert response.status_code == 413
    assert response.json()["detail"] == "The document has more than 20 characters of text. Split it into several files."
    assert client.get(f"/api/agents/{agent_id}/documents").json() == []
    assert client.post(f"/api/agents/{agent_id}/documents", files={"file": ("fits.txt", b"x" * 20, "text/plain")}).status_code == 201
