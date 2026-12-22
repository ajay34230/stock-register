#!/usr/bin/env python3
"""Decodes each PNG (or PDF page) with zxing-cpp and OpenCV and compares with the .txt beside it."""
import sys, glob, os
import cv2, numpy as np, zxingcpp, pymupdf

def read(image):
    found = zxingcpp.read_barcodes(image)
    a = found[0].text if found else None
    b = cv2.QRCodeDetector().detectAndDecode(image)[0] or None
    return a, b

failed = 0
for path in sorted(glob.glob(os.path.join(sys.argv[1], '*.png'))):
    expected = open(path[:-4] + '.txt', encoding='utf-8').read()
    a, b = read(cv2.imread(path))
    norm = lambda s: s and s.replace('\r\n', '\n')
    print(os.path.basename(path), 'zxing-cpp', 'OK' if norm(a) == expected else 'FAIL', '| opencv', 'OK' if norm(b) == expected else 'FAIL')
    failed += norm(a) != expected
for path in sorted(glob.glob(os.path.join(sys.argv[1], '*.pdf'))):
    expected = open(path[:-4] + '.txt', encoding='utf-8').read().split('\n=====\n')
    count, payload = int(expected[0]), expected[1]
    found = []
    for page in pymupdf.open(path):
        pix = page.get_pixmap(dpi=300, colorspace=pymupdf.csGRAY)
        image = np.frombuffer(pix.samples, np.uint8).reshape(pix.height, pix.width)
        found += [r.text.replace('\r\n', '\n') for r in zxingcpp.read_barcodes(image)]
    good = len(found) == count and all(t == payload for t in found)
    print(os.path.basename(path), 'labels', len(found), 'of', count, 'OK' if good else 'FAIL')
    failed += not good
sys.exit(1 if failed else 0)
