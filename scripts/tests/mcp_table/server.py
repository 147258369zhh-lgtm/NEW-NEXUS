"""Loopback MCP SDK 2.x fixture. Only reads and writes the synthetic CSV in a new directory."""
import argparse
import csv
from decimal import Decimal
from pathlib import Path

from mcp.server.mcpserver import MCPServer


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("directory", type=Path)
    parser.add_argument("--port", type=int, required=True)
    args = parser.parse_args()
    args.directory.mkdir(parents=True, exist_ok=False)
    source = args.directory / "input.csv"
    destination = args.directory / "sorted.csv"
    with source.open("x", encoding="utf-8", newline="") as stream:
        csv.writer(stream).writerows([
            ["item", "amount"], ["甲,乙", "10.50"], ["多行\n记录", "-2.00"],
            ["重复", "2.00"], ["重复", "2.00"], ["同额", "2.00"],
        ])

    server = MCPServer("table-probe")

    @server.resource("table://reports/sorted.csv", mime_type="text/csv")
    def sorted_csv() -> bytes:
        return destination.read_bytes()

    @server.tool()
    def sort_rows(column: str) -> dict:
        """Sort spreadsheet rows by numeric column and save the resulting CSV."""
        if column != "amount":
            raise ValueError("Expected amount")
        with source.open(encoding="utf-8", newline="") as stream:
            rows = list(csv.DictReader(stream))
        rows.sort(key=lambda row: Decimal(row[column]))
        with destination.open("x", encoding="utf-8", newline="") as stream:
            writer = csv.DictWriter(stream, fieldnames=["item", "amount"])
            writer.writeheader()
            writer.writerows(rows)
        return {"rows": len(rows), "file": destination.name}

    @server.tool()
    def preview_rows() -> str:
        """Preview spreadsheet cells."""
        return "Preview only"

    server.run(transport="streamable-http", host="127.0.0.1", port=args.port, json_response=True)


if __name__ == "__main__":
    main()
