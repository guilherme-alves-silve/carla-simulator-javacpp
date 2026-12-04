"""Builds the notebook .ipynb files from their .src sources.

The .src file is the editable source of a notebook: the blocks are
separated by a line with three percent signs, and a block that starts
with "#MD" becomes a markdown cell, everything else becomes a code
cell.

Usage: python make_nb.py <name_without_extension> <path_to_src>

Example: python make_nb.py 01_discovery 01_discovery.src
"""
import os
import sys

import nbformat as nbf

CELL_SEPARATOR = "\n%%%\n"


def build(name: str, source: str, kernel: str = "java-carla") -> str:
    """Writes the notebook of the given source and returns its path."""
    blocks = [b for b in source.split(CELL_SEPARATOR) if b.strip()]
    nb = nbf.v4.new_notebook()
    cells = []
    for block in blocks:
        text = block.strip("\n")
        if text.startswith("#MD"):
            cells.append(nbf.v4.new_markdown_cell(text[3:].strip()))
        else:
            cells.append(nbf.v4.new_code_cell(text))
    nb["cells"] = cells
    nb["metadata"] = {
        "kernelspec": {
            "display_name": "Java (CARLA)",
            "language": "java",
            "name": kernel,
        },
        "language_info": {"name": "java"},
    }
    path = os.path.join(
        os.path.dirname(os.path.abspath(sys.argv[2])), f"{name}.ipynb")
    with open(path, "w", encoding="utf-8") as handle:
        nbf.write(nb, handle)
    print(f"written: {path} ({len(cells)} cells)")
    return path


if __name__ == "__main__":
    with open(sys.argv[2], encoding="utf-8") as handle:
        build(sys.argv[1], handle.read())
