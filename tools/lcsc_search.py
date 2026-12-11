"""Search the offline JLCPCB/LCSC parts database (the jlcpcb.sqlite that Konnect's
download_jlcpcb_database fetches) from the command line.

    python lcsc_search.py <jlcpcb.sqlite> <term> [<term> ...] [--pkg TEXT] [--n 10]

Every term must appear in MFR_Part or Description (case-insensitive, SQL LIKE, so % is a
wildcard). --pkg filters on the package text. Results: in-stock first, Basic/Preferred
first, then by stock.
"""
import argparse
import sqlite3
import sys

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
ap.add_argument("db")
ap.add_argument("terms", nargs="+")
ap.add_argument("--pkg", default="")
ap.add_argument("--n", type=int, default=10)
a = ap.parse_args()

where, args = [], []
for t in a.terms:
    where.append("(MFR_Part LIKE ? OR Description LIKE ?)")
    args += [f"%{t}%", f"%{t}%"]
if a.pkg:
    where.append("Package LIKE ?")
    args.append(f"%{a.pkg}%")
sql = ("SELECT LCSC, MFR_Part, Package, Library_Type, Stock, Price, substr(Description,1,70) "
       "FROM components WHERE " + " AND ".join(where) +
       " ORDER BY (Stock>0) DESC, (Library_Type IN ('Basic','Preferred')) DESC, Stock DESC LIMIT ?")
for r in sqlite3.connect(a.db).execute(sql, args + [a.n]):
    lcsc, mfr, pkg, lib, stock, price, desc = r
    print(f"{lcsc:<10} {mfr[:24]:<24} {pkg[:18]:<18} {lib[:9]:<9} {stock:>8}  ${price or 0:<7.4g} {desc}")
