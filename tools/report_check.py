#!/usr/bin/env python3
"""Opens the exported test reports with independent libraries."""
import sys, openpyxl, pymupdf

folder = sys.argv[1]
sheet = openpyxl.load_workbook(folder + '/stock.xlsx').active
rows = list(sheet.iter_rows())
values = [c.value for r in rows[1:] for c in r]
formula = [c for r in rows for c in r if c.data_type == 'f']
ok = not formula and '007' in values and 0.125 in values and any(str(v).startswith('=HYPERLINK') for v in values) and 'सरसों का तेल' in values
print('xlsx', 'rows', len(rows) - 1, 'formulas', len(formula), 'OK' if ok else 'FAIL')
pdf = pymupdf.open(folder + '/ledger.pdf')
print('pdf pages', pdf.page_count)
pdf[0].get_pixmap(dpi=80).save(folder + '/ledger-page1.png')
sys.exit(0 if ok and pdf.page_count > 1 else 1)
