#!/usr/bin/env python3
"""Genera los manuales en formato APA 7 (LaTeX -> PDF y DOCX) para cada curso.
Requiere: pandoc, pdflatex (+latexmk), python-docx.   Uso: python3 herramientas/construir_manuales.py
"""
import re, shutil, subprocess, sys, tempfile
from pathlib import Path
from docx import Document
from docx.shared import Pt, Inches
from docx.enum.text import WD_ALIGN_PARAGRAPH, WD_LINE_SPACING, WD_BREAK
from docx.oxml.ns import qn
from docx.oxml import OxmlElement

RAIZ = Path(__file__).resolve().parent.parent
DOCS = RAIZ / "docs"
PANDOC = shutil.which("pandoc") or sys.exit("Falta pandoc")
UNIVERSIDAD = "Universidad Nacional de Juliaca"
CARRERA = "Carrera de Ingeniería de Software y Sistemas"
FECHA = "13 de diciembre de 2026"
BASE = ["Hanco Pomari Beto Cuquin", "Taza Condori Josue Daniel", "Yujra Ramirez Luis Fernando", "Mamani Flores Eberth Paulo"]
CURSOS = {
    "formulacion": dict(curso="Formulación y Evaluación de Proyectos", docente="Roel Dante Gomes Apaza", autores=BASE),
    "dinamica": dict(curso="Dinámica de Sistemas", docente="Tipo Mamani Noé Wilber", autores=BASE + ["Gonzales Yerba Jean Piere"]),
}
MANUALES = {"Instalacion": "Manual de instalación de TrafiTrack", "Configuracion": "Manual de configuración de TrafiTrack", "Uso": "Manual de uso de TrafiTrack"}
CAPTIONS = {"| Componente": "Requisitos de instalación", "| Comando": "Modos de ejecución", "| Síntoma": "Problemas frecuentes y solución",
            "| Variable": "Variables de entorno", "| Ruta": "Archivos de datos"}

def preparar_md(src: Path) -> str:
    t = src.read_text()
    t = re.sub(r"\A# .*\n", "", t)                                   # el título va en la portada
    t = re.sub(r"^(#+) \d+(\.\d+)*\.? ", r"\1 ", t, flags=re.M)      # APA: encabezados sin numerar
    L, out, i = t.split("\n"), [], 0
    while i < len(L):
        out.append(L[i])
        cab = next((v for k, v in CAPTIONS.items() if L[i].startswith(k)), None)
        if cab:
            i += 1
            while i < len(L) and L[i].startswith("|"): out.append(L[i]); i += 1
            out += ["", f": {cab}"]; continue
        i += 1
    return "\n".join(out)

CABECERA_TEX = r"""
\usepackage{graphicx}\usepackage{tgtermes}\usepackage{indentfirst}\usepackage{setspace}\usepackage{fancyhdr}\usepackage{titlesec}\usepackage{caption}\usepackage{etoolbox}\usepackage{float}
\doublespacing
\setlength{\parindent}{0.5in}\setlength{\parskip}{0pt}
\pagestyle{fancy}\fancyhf{}\fancyhead[R]{\thepage}\renewcommand{\headrulewidth}{0pt}
\fancypagestyle{plain}{\fancyhf{}\fancyhead[R]{\thepage}\renewcommand{\headrulewidth}{0pt}}
\titleformat{\section}{\normalfont\bfseries\centering}{}{0pt}{}
\titleformat{\subsection}{\normalfont\bfseries}{}{0pt}{}
\titleformat{\subsubsection}{\normalfont\bfseries\itshape}{}{0pt}{}
\titlespacing*{\section}{0pt}{0pt}{0pt}\titlespacing*{\subsection}{0pt}{0pt}{0pt}\titlespacing*{\subsubsection}{0pt}{0pt}{0pt}
\captionsetup{labelfont=bf,textfont=it,labelsep=newline,justification=raggedright,singlelinecheck=false,position=top}
\AtBeginEnvironment{longtable}{\singlespacing\small}
\AtBeginEnvironment{verbatim}{\singlespacing\small}
\AtBeginEnvironment{Highlighting}{\singlespacing\small}
\AtBeginEnvironment{quote}{\singlespacing}
"""
FILTRO_LUA = r"""
function Div(d)
  if d.attributes["custom-style"] == "Referencia" and FORMAT:match("latex") then
    return { pandoc.RawBlock("latex", "\\begingroup\\setlength{\\parindent}{-0.5in}\\setlength{\\leftskip}{0.5in}"), d, pandoc.RawBlock("latex", "\\endgroup") }
  end
end
function Figure(f)  -- APA: numero y titulo ARRIBA de la figura
  if FORMAT:match("latex") then
    local cap = pandoc.utils.stringify(f.caption.long)
    local img = pandoc.utils.stringify(f.content)
    return f
  end
end
"""

def portada_tex(titulo, c):
    aut = r" \\ ".join(c["autores"])
    return rf"""\thispagestyle{{plain}}
\begin{{center}}
\includegraphics[height=2.2cm]{{logo-universidad.png}}\hspace{{2cm}}\includegraphics[height=2.4cm]{{logo-carrera.png}}\\[1.5\baselineskip]
\textbf{{{titulo}}}\\[2\baselineskip]
{aut}\\[1\baselineskip]
{UNIVERSIDAD}\\
{CARRERA}\\
{c['curso']}\\
{c['docente']}\\
{FECHA}
\end{{center}}
\newpage
\begin{{center}}\textbf{{{titulo}}}\end{{center}}
"""

def figuras_arriba(tex: str) -> str:   # mueve \caption antes de \includegraphics (APA 7)
    def mover(m):
        cuerpo = m.group(0)
        cap = re.search(r"\\caption\{.*?\}(?=\\label|\n\\end|\s*\\end)", cuerpo, re.S)
        if not cap: return cuerpo
        c = cap.group(0); sin = cuerpo.replace(c, "")
        return sin.replace("\\centering", "\\centering\n" + c, 1)
    return re.sub(r"\\begin\{figure\}.*?\\end\{figure\}", mover, tex, flags=re.S)

def estilo_docx(ruta: Path, titulo, c):
    d = Document(ruta)
    def fuente(est, bold=None, ital=None, size=12, interl=2.0, align=None, sangria=None):
        est.font.name = "Times New Roman"; est.font.size = Pt(size)
        rf = est.element.rPr.rFonts
        for a in ("asciiTheme", "hAnsiTheme", "eastAsiaTheme", "cstheme"): rf.attrib.pop(qn("w:" + a), None)
        rf.set(qn("w:eastAsia"), "Times New Roman"); rf.set(qn("w:cs"), "Times New Roman")
        est.font.color.rgb = None
        if bold is not None: est.font.bold = bold
        if ital is not None: est.font.italic = ital
        pf = est.paragraph_format; pf.space_before = Pt(0); pf.space_after = Pt(0)
        pf.line_spacing = interl
        if align is not None: pf.alignment = align
        if sangria is not None: pf.first_line_indent = sangria
    for n in d.styles:
        if n.type == 1 and n.name in ("Normal", "Body Text", "First Paragraph", "Compact", "Table Caption", "Image Caption", "Captioned Figure", "Figure", "Block Text", "Referencia"):
            fuente(n, interl=1.0 if n.name == "Compact" else 2.0, sangria=Inches(0.5) if n.name in ("Body Text", "First Paragraph") else None)
    for k, (b, i, al) in {"Heading 1": (True, False, WD_ALIGN_PARAGRAPH.CENTER), "Heading 2": (True, False, WD_ALIGN_PARAGRAPH.LEFT), "Heading 3": (True, True, WD_ALIGN_PARAGRAPH.LEFT)}.items():
        fuente(d.styles[k], bold=b, ital=i, align=al)
    for n in ("Table Caption", "Image Caption"): fuente(d.styles[n], ital=True, interl=2.0, align=WD_ALIGN_PARAGRAPH.LEFT)
    if "Referencia" in [s.name for s in d.styles]:
        r = d.styles["Referencia"]; r.paragraph_format.left_indent = Inches(0.5); r.paragraph_format.first_line_indent = Inches(-0.5)
    for s in d.sections:
        s.left_margin = s.right_margin = s.top_margin = s.bottom_margin = Inches(1)
        p = s.header.paragraphs[0]; p.alignment = WD_ALIGN_PARAGRAPH.RIGHT
        r = p.add_run()
        for tipo, txt in (("begin", None), (None, "PAGE"), ("end", None)):
            if tipo: e = OxmlElement("w:fldChar"); e.set(qn("w:fldCharType"), tipo)
            else: e = OxmlElement("w:instrText"); e.set(qn("xml:space"), "preserve"); e.text = txt
            r._r.append(e)
        r.font.name = "Times New Roman"; r.font.size = Pt(12)
    # tablas en 1 espacio y Times
    for t in d.tables:
        for fila in t.rows:
            for cel in fila.cells:
                for p in cel.paragraphs:
                    p.paragraph_format.line_spacing = 1.0; p.paragraph_format.first_line_indent = 0
                    for r in p.runs: r.font.size = Pt(10); r.font.name = "Times New Roman"
    # portada: se inserta antes del primer parrafo
    primero = d.paragraphs[0]
    def antes(texto, bold=False, vacio=False):
        p = primero.insert_paragraph_before("", style="Normal")
        p.alignment = WD_ALIGN_PARAGRAPH.CENTER; p.paragraph_format.first_line_indent = 0
        if texto:
            r = p.add_run(texto); r.bold = bold
        return p
    lp = antes("")
    lp.add_run().add_picture(str(DOCS / "img" / "logo-universidad.png"), height=Inches(0.9)); lp.add_run("      ")
    lp.add_run().add_picture(str(DOCS / "img" / "logo-carrera.png"), height=Inches(1.0))
    antes(""); antes(titulo, True); antes("")
    for a in c["autores"]: antes(a)
    antes(UNIVERSIDAD); antes(CARRERA); antes(c["curso"]); antes(c["docente"])
    p = antes(FECHA); p.add_run().add_break(WD_BREAK.PAGE)
    antes(titulo, True)
    d.save(ruta)

def construir(clave, c, n, titulo, tmp):
    carpeta = DOCS / clave; (carpeta / "latex").mkdir(parents=True, exist_ok=True)
    md = tmp / f"{n}.md"; md.write_text(preparar_md(DOCS / "fuente" / f"Manual_{n}.md"))
    (tmp / "h.tex").write_text(CABECERA_TEX); (tmp / "b.tex").write_text(portada_tex(titulo, c)); (tmp / "f.lua").write_text(FILTRO_LUA)
    nombre = f"Manual_{n}"
    comun = [PANDOC, str(md), "-f", "markdown+autolink_bare_uris-smart", "--shift-heading-level-by=-1", "--columns=60",
             "--resource-path", str(DOCS / "fuente"), "--lua-filter", str(tmp / "f.lua"), "-V", "lang=es"]
    tex = carpeta / "latex" / f"{nombre}.tex"
    subprocess.run(comun + ["-s", "--syntax-highlighting=none", "-V", "documentclass=article", "-V", "fontsize=12pt", "-V", "geometry:margin=1in",
                   "-V", "indent=true", "-V", "colorlinks=false", "-H", str(tmp / "h.tex"), "-B", str(tmp / "b.tex"), "-o", str(tex)], check=True)
    tex.write_text(figuras_arriba(tex.read_text()))
    for f in (DOCS / "img").glob("*.png"): shutil.copy(f, tex.parent / f.name)
    tex.write_text(tex.read_text().replace("../img/", ""))
    r = subprocess.run(["latexmk", "-pdf", "-interaction=nonstopmode", "-quiet", tex.name], cwd=tex.parent, capture_output=True, text=True)
    pdf = tex.with_suffix(".pdf")
    if not pdf.exists(): print(r.stdout[-1500:]); sys.exit(f"LaTeX fallo en {nombre}")
    shutil.move(pdf, carpeta / pdf.name)
    for e in ("aux", "log", "fls", "fdb_latexmk", "out", "toc"): (tex.with_suffix("." + e)).unlink(missing_ok=True)
    for f in tex.parent.glob("*.png"): f.unlink()
    docx = carpeta / f"{nombre}.docx"
    subprocess.run(comun + ["-t", "docx", "-o", str(docx)], check=True)
    estilo_docx(docx, titulo, c)
    print("OK", clave, nombre)

if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as t:
        for clave, c in CURSOS.items():
            for n, titulo in MANUALES.items(): construir(clave, c, n, titulo, Path(t))
