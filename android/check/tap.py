"""Finds a text on the phone's screen: tap.py see "text" | tap.py tap "text"."""
import re, subprocess, sys, time, xml.etree.ElementTree as T

what, text = sys.argv[1:3]
for attempt in range(30):
    subprocess.run(['adb', 'shell', 'uiautomator', 'dump', '/sdcard/ui.xml'], capture_output=True)
    xml = subprocess.run(['adb', 'exec-out', 'cat', '/sdcard/ui.xml'], capture_output=True).stdout.decode('utf-8', 'replace')
    try:
        nodes = list(T.fromstring(xml).iter('node'))
    except T.ParseError:
        nodes = []
    for n in nodes:
        if text.lower() in n.get('text', '').lower():
            print('on the screen:', n.get('text'))
            if what == 'tap':
                x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
                subprocess.run(['adb', 'shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2)], check=True)
            sys.exit(0)
    time.sleep(1)
print('NOT on the screen:', text, '| there is:', [n.get('text') for n in nodes if n.get('text')])
sys.exit(1)
