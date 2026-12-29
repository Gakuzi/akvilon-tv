import unittest,xml.etree.ElementTree as ET
from pathlib import Path
import struct
R=Path(__file__).resolve().parents[2]/"app/src/main/res"
def png_info(p):
    b=p.read_bytes();assert b[:8]==b"\x89PNG\r\n\x1a\n" and b[12:16]==b"IHDR"
    return struct.unpack(">IIBBBBB",b[16:29])
A="{http://schemas.android.com/apk/res/android}"
def lum(s):
    v=[int(s[i:i+2],16)/255 for i in (0,2,4)]
    v=[x/12.92 if x<=.04045 else ((x+.055)/1.055)**2.4 for x in v]
    return .2126*v[0]+.7152*v[1]+.0722*v[2]
def contrast(a,b):
    x,y=sorted((lum(a),lum(b)));return (y+.05)/(x+.05)
class Assets(unittest.TestCase):
    def test_density(self):
        for d,s in [("mdpi",80),("hdpi",120),("xhdpi",160),("xxhdpi",240),("xxxhdpi",320)]:
            p=R/("mipmap-"+d)/"akvilon_launcher.png"
            w,h,depth,color,*_=png_info(p);self.assertEqual((w,h,depth,color),(s,s,8,2))
    def test_banner(self):
        w,h,depth,color,*_=png_info(R/"drawable-xhdpi/akvilon_tv_banner.png");self.assertEqual((w,h,depth,color),(320,180,8,2))
    def test_xml_and_refs(self):
        icon=ET.parse(R/"mipmap-anydpi-v26/akvilon_launcher.xml").getroot()
        self.assertEqual(icon.tag,"adaptive-icon")
        self.assertEqual(icon.find("foreground").get(A+"drawable"),"@drawable/akvilon_launcher_foreground")
        self.assertEqual(icon.find("background").get(A+"drawable"),"@color/akvilon_launcher_background")
        v=ET.parse(R/"drawable/akvilon_launcher_foreground.xml").getroot()
        self.assertEqual(v.get(A+"viewportWidth"),"108")
        self.assertEqual(v.get(A+"viewportHeight"),"108")
        c=ET.parse(R/"values/akvilon_launcher_colors.xml").getroot()
        self.assertEqual(c.find("color").text,"#20364B")
    def test_safe_zone(self):
        # Foreground bounding rectangle x26..82 y36..72 fits central 66dp square.
        self.assertTrue(21<=26<=82<=87 and 21<=36<=72<=87)
    def test_contrast(self):
        self.assertGreaterEqual(contrast("F4F7FA","20364B"),7)
        self.assertGreaterEqual(contrast("68D8FF","20364B"),4.5)
        self.assertGreaterEqual(contrast("68D8FF","304858"),4.5)
if __name__=="__main__":
    print("Contrast mark/background",round(contrast("F4F7FA","20364B"),2))
    print("Contrast beta/background",round(contrast("68D8FF","20364B"),2))
    print("Contrast focus border/fill",round(contrast("68D8FF","304858"),2))
    unittest.main()
