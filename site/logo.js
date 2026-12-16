// The live OptiCore mark, the same as in the program (com.winx.ui.LiveLogo and
// PixelWordmark): a pixel asterisk whose spokes, one at a time, dissolve into
// flickering 0/1 digits and assemble back, and the slanted OPTICORE wordmark.
(function () {
  "use strict";

  const GRID = [
    ".................XXXX..................",
    ".................XXXXX....XX...........",
    ".................XXXXX....XXXX.........",
    ".................XXXXX...XXXXXX........",
    ".................XXXXX...XXXXXX........",
    ".................XXXXX..XXXXXX.........",
    ".................XXXXX..XXXXXX.........",
    "....X............XXXXX.XXXXXX..........",
    "...XXXX..........XXXXXXXXXXXX..........",
    "...XXXXXX........XXXXXXXXXXX...........",
    "..XXXXXXXX.......XXXXXXXXXX............",
    "..XXXXXXXXXX.....XXXXXXXXXX............",
    "...XXXXXXXXXXX...XXXXXXXXX.............",
    ".....XXXXXXXXXXX.XXXXXXXXX.............",
    ".......XXXXXXXXXXXXXXXXXX..............",
    ".........XXXXXXXXXXXXXXX...............",
    "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
    "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
    "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
    "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
    "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
    "...............XXXXXXXXXXXXXX..........",
    "..............XXXXXXXXXXXXXXXXX........",
    "..............XXXXXXXXXXXXXXXXXXX......",
    ".............XXXXXXXXX..XXXXXXXXXXX....",
    ".............XXXXXXXXX....XXXXXXXXXX...",
    "............XXXXXXXXXX.....XXXXXXXXXX..",
    "............XXXXXXXXXX.......XXXXXXXX..",
    "...........XXXXXXXXXXX.........XXXXX...",
    "..........XXXXXX.XXXXX...........XXX...",
    "..........XXXXXX.XXXXX............X....",
    ".........XXXXXX..XXXXX.................",
    ".........XXXXXX..XXXXX.................",
    "........XXXXXX...XXXXX.................",
    "........XXXXXX...XXXXX.................",
    "..........XXX....XXXXX.................",
    ".................XXXXX.................",
    ".................XXXXX.................",
  ];
  const ROWS = GRID.length, COLS = GRID[0].length;
  const CENTER_ROW = 18, CENTER_COL = 19, STAR_ROW = 21;
  const FPS = 10, GLITCH_TICKS = 46;
  const SQUARE = "#F2F2F2", DIGIT = "#B8B8B8", DIM = "#767676";
  const GAP = 1;
  const FONT = '"WINX Terminal", Consolas, monospace';

  const O = ["######", "##..##", "##..##", "##..##", "##..##", "##..##", "######"];
  const LETTERS = [
    O,
    ["######", "##..##", "##..##", "######", "##....", "##....", "##...."],
    ["######", "..##..", "..##..", "..##..", "..##..", "..##..", "..##.."],
    ["##", "##", "##", "##", "##", "##", "##"],
    ["######", "##....", "##....", "##....", "##....", "##....", "######"],
    O,
    ["######", "##..##", "##..##", "#####.", "##.##.", "##..##", "##..##"],
    ["######", "##....", "##....", "#####.", "##....", "##....", "######"],
  ];

  const cells = [];
  const spokeLength = new Array(8).fill(0);
  const digits = [];
  for (let r = 0; r < ROWS; r++) {
    digits.push([]);
    for (let c = 0; c < COLS; c++) {
      digits[r].push(Math.random() < 0.5 ? "1" : "0");
      if (GRID[r][c] !== "X") continue;
      const dy = CENTER_ROW - r, dx = c - CENTER_COL;
      const angle = Math.atan2(dy, dx) * 180 / Math.PI;
      const spoke = (((Math.round(angle / 45) % 8) + 8) % 8);
      const dist = Math.hypot(dx, dy);
      cells.push({ row: r, col: c, spoke, dist });
      spokeLength[spoke] = Math.max(spokeLength[spoke], dist);
    }
  }

  const star = document.getElementById("asterisk");
  const word = document.getElementById("wordmark");
  if (!star || !word) return;
  const g = star.getContext("2d");
  const still = window.matchMedia("(prefers-reduced-motion: reduce)");

  let cell = 6, tick = 0, glitchSpoke = 1, glitchStart = -GLITCH_TICKS / 2;
  let sparks = [], timer = null, onScreen = true;

  // Canvas pixels follow the screen's own density, so squares stay sharp.
  function fit(canvas, w, h) {
    const k = window.devicePixelRatio || 1;
    canvas.width = Math.round(w * k);
    canvas.height = Math.round(h * k);
    canvas.style.width = w + "px";
    canvas.style.height = h + "px";
    const ctx = canvas.getContext("2d");
    ctx.setTransform(k, 0, 0, k, 0, 0);
    return ctx;
  }

  function layout() {
    // wide screens: the name beside the asterisk, as in the program; narrow: under it
    const wide = window.innerWidth >= 820;
    cell = window.innerWidth >= 1240 ? 6 : wide ? 5 : 3;
    fit(star, COLS * cell, ROWS * cell);
    const room = Math.min(window.innerWidth - 48, 420);
    drawWordmark(wide ? ROWS * cell * 0.55 : Math.floor((room - 6) / 6.6));
    drawStar();
  }

  function dissolveDepth() {
    const t = (tick - glitchStart) / GLITCH_TICKS;
    const tri = t < 0.5 ? t * 2 : (1 - t) * 2;
    return Math.max(0, Math.min(1, tri)) * 0.6;
  }

  function addSpark() {
    const c = cells[Math.floor(Math.random() * cells.length)];
    const r = c.row + Math.floor(Math.random() * 3) - 1;
    const col = c.col + Math.floor(Math.random() * 5) - 2;
    if (r < 0 || r >= ROWS || col < 0 || col >= COLS || GRID[r][col] === "X") return;
    sparks.push({ row: r, col, ch: "0011*"[Math.floor(Math.random() * 5)], until: tick + 3 + Math.floor(Math.random() * 6) });
  }

  function step() {
    tick++;
    if (tick - glitchStart >= GLITCH_TICKS) {
      let next;
      do next = Math.floor(Math.random() * 8); while (next === glitchSpoke);
      glitchSpoke = next;
      glitchStart = tick;
    }
    for (let i = 0; i < 40; i++) {
      const r = Math.floor(Math.random() * ROWS), c = Math.floor(Math.random() * COLS);
      digits[r][c] = digits[r][c] === "0" ? "1" : "0";
    }
    sparks = sparks.filter(s => s.until > tick);
    if (Math.random() < 1 / 3) addSpark();
    drawStar();
  }

  function drawStar() {
    const w = COLS * cell, h = ROWS * cell;
    g.clearRect(0, 0, w, h);
    const digitFont = "bold " + cell * 1.45 + "px " + FONT;
    g.font = digitFont;
    g.textAlign = "center";
    const gap = Math.max(1, cell / 7);
    const depth = dissolveDepth();
    const cutoff = spokeLength[glitchSpoke] * (1 - depth);
    let front = null;

    for (const c of cells) {
      const x = c.col * cell, y = c.row * cell;
      const dissolved = c.spoke === glitchSpoke && c.dist > 2.5 && c.dist >= cutoff && depth > 0;
      if (dissolved) {
        const edge = c.dist < cutoff + 2;
        if (edge || (c.row + c.col + Math.floor(tick / 3)) % 3 !== 0) {
          g.fillStyle = edge ? DIGIT : DIM;
          g.fillText(digits[c.row][c.col], x + cell / 2, y + cell * 0.95);
        }
        if (!front || c.dist < front.dist) front = c;
      } else {
        g.fillStyle = SQUARE;
        g.fillRect(x, y, cell - gap, cell - gap);
      }
    }

    // stars under the bar, with one bright star running along
    g.font = "bold " + cell * 2.1 + "px " + FONT;
    const run = tick % COLS;
    for (let col = 0; col < COLS; col++) {
      if (GRID[STAR_ROW][col] === "X") continue;
      g.fillStyle = Math.abs(col - run) < 2 ? SQUARE : DIGIT;
      g.fillText("*", col * cell + cell / 2, STAR_ROW * cell + cell * 1.35);
    }
    g.font = digitFont;
    g.fillStyle = DIGIT;
    for (const s of sparks) g.fillText(s.ch, s.col * cell + cell / 2, s.row * cell + cell * 0.95);

    if (front && Math.floor(tick / 4) % 2 === 0) {
      g.fillRect(front.col * cell + cell * 0.2, (front.row - 1) * cell + cell * 0.2, cell * 0.6, cell * 0.6);
    }
  }

  function drawWordmark(height) {
    const SLANT = 0.24, LETTER_HEIGHT = 0.86;
    const unit = height * LETTER_HEIGHT / 7;
    const top = (height - unit * 7) / 2;
    let units = 0;
    LETTERS.forEach((l, i) => { units += l[0].length + (i > 0 ? GAP : 0); });
    const ghost = Math.max(3, Math.round(unit * 0.3));
    const width = Math.ceil(units * unit + SLANT * height + ghost);
    const ctx = fit(word, width, height);
    const k = window.devicePixelRatio || 1;
    ctx.clearRect(0, 0, width, height);
    ctx.setTransform(k, 0, -SLANT * k, k, SLANT * height * k, 0);
    letters(ctx, unit, top, 0, "#5C5C5C");
    letters(ctx, unit, top, ghost, "#F2F2F2");
    // scan lines across the letters
    ctx.setTransform(k, 0, 0, k, 0, 0);
    const lineStep = Math.max(4, Math.round(unit * 0.62));
    for (let y = top + lineStep - 1; y < top + unit * 7; y += lineStep) ctx.clearRect(0, Math.round(y), width, 1);
  }

  function letters(ctx, unit, top, dx, color) {
    ctx.fillStyle = color;
    let x = dx;
    for (const letter of LETTERS) {
      letter.forEach((row, r) => {
        let c = 0;
        while (c < row.length) {
          if (row[c] !== "#") { c++; continue; }
          let end = c;
          while (end < row.length && row[end] === "#") end++;
          ctx.fillRect(x + c * unit, top + r * unit, (end - c) * unit + 0.5, unit + 0.5);
          c = end;
        }
      });
      x += (letter[0].length + GAP) * unit;
    }
  }

  // Runs only while the logo is on screen, the tab is open and motion is welcome.
  function update() {
    const run = onScreen && !document.hidden && !still.matches;
    if (run && !timer) timer = setInterval(step, 1000 / FPS);
    if (!run && timer) { clearInterval(timer); timer = null; }
  }

  if ("IntersectionObserver" in window) {
    new IntersectionObserver(e => { onScreen = e[0].isIntersecting; update(); }).observe(star);
  }
  document.addEventListener("visibilitychange", update);
  still.addEventListener("change", update);
  let resizeTimer;
  window.addEventListener("resize", () => { clearTimeout(resizeTimer); resizeTimer = setTimeout(layout, 150); });

  layout();
  update();
  // the digits use the pixel font: draw again once it has loaded
  if (document.fonts) document.fonts.ready.then(drawStar);
})();
