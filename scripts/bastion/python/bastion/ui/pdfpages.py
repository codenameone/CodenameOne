"""The smallest PDF a printer takes: one image per page, each an RGB bitmap
deflated, every page the size it was asked for."""
import zlib


class PdfPages:
    def __init__(self, widthPoints, heightPoints):
        self.widthPoints = widthPoints
        self.heightPoints = heightPoints
        self.images = []
        self.sizes = []

    def add(self, argb, width, height):
        """A page from ARGB pixels, ``width`` by ``height``."""
        raw = bytearray(width * height * 3)
        at = 0
        for pixel in argb:
            raw[at] = (pixel >> 16) & 0xff
            raw[at + 1] = (pixel >> 8) & 0xff
            raw[at + 2] = pixel & 0xff
            at += 3
        self.images.append(zlib.compress(bytes(raw)))
        self.sizes.append((width, height))

    def pageCount(self):
        return len(self.images)

    def toBytes(self):
        out = bytearray()
        offsets = []
        out += b"%PDF-1.4\n"
        offsets.append(len(out))
        out += b"1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n"
        kids = "".join(str(3 + at * 3) + " 0 R " for at in range(len(self.images)))
        offsets.append(len(out))
        out += ("2 0 obj\n<< /Type /Pages /Kids [" + kids + "] /Count " + str(len(self.images))
                + " >>\nendobj\n").encode("ascii")
        w = str(self.widthPoints)
        h = str(self.heightPoints)
        for at, image in enumerate(self.images):
            page = 3 + at * 3
            size = self.sizes[at]
            draw = "q " + w + " 0 0 " + h + " 0 0 cm /P Do Q\n"
            offsets.append(len(out))
            out += (str(page) + " 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + w + " " + h
                    + "] /Resources << /XObject << /P " + str(page + 2) + " 0 R >> >> /Contents "
                    + str(page + 1) + " 0 R >>\nendobj\n").encode("ascii")
            offsets.append(len(out))
            out += (str(page + 1) + " 0 obj\n<< /Length " + str(len(draw)) + " >>\nstream\n" + draw
                    + "endstream\nendobj\n").encode("ascii")
            offsets.append(len(out))
            out += (str(page + 2) + " 0 obj\n<< /Type /XObject /Subtype /Image /Width " + str(size[0])
                    + " /Height " + str(size[1]) + " /ColorSpace /DeviceRGB /BitsPerComponent 8"
                    + " /Filter /FlateDecode /Length " + str(len(image)) + " >>\nstream\n").encode("ascii")
            out += image
            out += b"\nendstream\nendobj\n"
        xref = len(out)
        out += ("xref\n0 " + str(len(offsets) + 1) + "\n0000000000 65535 f \n").encode("ascii")
        for offset in offsets:
            out += (str(offset).rjust(10, "0") + " 00000 n \n").encode("ascii")
        out += ("trailer\n<< /Size " + str(len(offsets) + 1) + " /Root 1 0 R >>\nstartxref\n"
                + str(xref) + "\n%%EOF\n").encode("ascii")
        return bytes(out)
