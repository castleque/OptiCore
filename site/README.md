# OptiCore website

A static one-page site: plain HTML, CSS and JavaScript, no build step and no packages.

- `index.html` - the main page: header, logo, install menu, place for a video, footer
- `about.html` - About: what the program is for and what each tool does, with screenshots
- `shots/` - screenshots of the tools: copies of `docs/screen-*.png`; `startup.png` and `services.png` come from the Linux check on GitHub (`packaging/check-linux.sh`)
- `vercel.json` - serves `about.html` as `/about`
- `style.css` - monochrome terminal style of the program
- `logo.js` - the live logo, ported from `com.winx.ui.LiveLogo` and `PixelWordmark`
- `i18n.js` - texts in Russian, English and Kyrgyz (tool texts come from the program's language files)
- `main.js` - the language menu, the install menu, download links, the screenshot viewer
- `fonts/WinxTerminal.ttf` - the program's own pixel font (`packaging/FontGen.java`)

Download links: the page asks the GitHub API for the latest release
(`/repos/castleque/OptiCore/releases/latest`, which skips pre-releases), and every item
of the install menu downloads its file directly: the Windows installer and ZIP, the Linux
DEB and TAR.GZ, the Android APK. A file that is not in the release is shown as coming in
the next version. If GitHub does not answer, the links open the release page.

## Run locally

```
python -m http.server 5178 --directory site
```

Then open http://localhost:5178.

## Deploy on Vercel

Import the repository in Vercel, set **Root Directory** to `site`,
Framework Preset to **Other**, and leave the build command empty.
