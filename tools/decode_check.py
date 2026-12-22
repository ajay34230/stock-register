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
    found, second = [], []
    for page in pymupdf.open(path):
        pix = page.get_pixmap(dpi=300, colorspace=pymupdf.csGRAY)
        image = np.frombuffer(pix.samples, np.uint8).reshape(pix.height, pix.width)
        for r in zxingcpp.read_barcodes(image):
            found.append(r.text.replace('\r\n', '\n'))
            # Second decoder: OpenCV on the same code, cut out with a margin.
            corners = [r.position.top_left, r.position.top_right, r.position.bottom_right, r.position.bottom_left]
            xs, ys = [c.x for c in corners], [c.y for c in corners]
            m = (max(xs) - min(xs)) // 6
            crop = image[max(min(ys) - m, 0):max(ys) + m, max(min(xs) - m, 0):max(xs) + m]
            # OpenCV sometimes misses a clean code at one scale, so a miss is tried again at the other.
            text = ''
            for scale in (1, 2):
                sized = cv2.resize(crop, None, fx=scale, fy=scale, interpolation=cv2.INTER_NEAREST)
                text = text or cv2.QRCodeDetector().detectAndDecode(sized)[0]
            second.append(text.replace('\r\n', '\n'))
    good = len(found) == count and all(t == payload for t in found + second)
    print(os.path.basename(path), 'labels', len(found), 'of', count, '| opencv', sum(t == payload for t in second), '|', 'OK' if good else 'FAIL')
    failed += not good
sys.exit(1 if failed else 0)
