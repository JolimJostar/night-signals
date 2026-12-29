'use strict';

// Small, deterministic night landscapes, painted at pixel resolution.
function paintScene(canvas) {
  const type = canvas.dataset.scene;
  const group = Chain.events.get(type)?.color || 'purple';
  const palettes = {
    blue: ['#0b1936','#3478ba','#98e0ff','#2b5586','#193d67','#0f2441','#071427'],
    purple: ['#181333','#6654b1','#e5bbff','#50458a','#332e62','#1d1c40','#0d0d23'],
    amber: ['#261932','#bc654a','#ffdb8c','#8d4f50','#5e3640','#361f32','#1c1322'],
    mint: ['#091e33','#237f8e','#a7ffdf','#24626e','#114250','#0e2c3b','#071724'],
    rose: ['#260e2d','#ae4777','#ffc1b4','#7a365d','#502547','#331b36','#1c1025']
  };
  const [sky, dusk, light, far, mid, near, ink] = palettes[group];
  const w = canvas.width, h = canvas.height, x = Math.floor(w / 2);
  const c = canvas.getContext('2d');
  let seed = w * 101 + type.length;
  const random = n => {
    seed = (seed * 16807) % 2147483647;
    return Math.floor(seed / 2147483647 * n);
  };
  function block(color, a, b, width = 1, height = 1) {
    c.fillStyle = color;
    c.fillRect(Math.floor(a), Math.floor(b), width, height);
  }
  function disc(color, a, b, r) {
    for (let i = -r; i <= r; i++) {
      const span = Math.floor(Math.sqrt(r * r - i * i));
      block(color, a - span, b + i, span * 2 + 1);
    }
  }
  const gradient = c.createLinearGradient(0, 0, 0, h * .78);
  gradient.addColorStop(0, sky);
  gradient.addColorStop(.72, dusk);
  gradient.addColorStop(1, light);
  block(gradient, 0, 0, w, h);
  for (let i = 0; i < w / 2; i++) {
    const a = random(w), b = random(h * .57);
    block(light, a, b);
    if (random(15) === 0) {
      block(light, a - 1, b, 3);
      block(light, a, b - 1, 1, 3);
    }
  }
  const moon = Math.floor(w * (type === 'quiet' ? .5 : .32));
  c.globalAlpha = .14;
  disc(light, moon, 16, 13);
  disc(light, moon, 16, 10);
  c.globalAlpha = 1;
  disc(light, moon, 16, 7);
  block('#fffbe9', moon - 3, 11, 6, 2);
  for (let i = 0; i < w / 6; i++)
    block(light + '44', random(w), 19 + random(14), 3 + random(18));
  function pine(color, a, b, size) {
    block(color, a - 1, b - size, 2, size);
    for (let i = 0; i < size * .86; i++) {
      const r = Math.floor((i * .24) * (.55 + (i % 6) / 10));
      block(color, a - r, b - size + i, r * 2 + 1);
    }
  }
  for (const [j, color] of [far, mid, near].entries()) {
    for (let i = 0; i < w; i++) {
      const y = 36 + 6 * j + Math.sin(i / 11 + j) * 3 - Math.abs(i - x) / w * 9 + random(2);
      block(color, i, y, 1, h);
      if (!random(5)) pine(color, i, y + 2, 3 + random(6 + j * 3));
    }
  }
  block(ink, 0, 49, w, 15);
  for (let y = 43; y < 64; y++) {
    const r = Math.floor((y - 40) * .84);
    const a = x - Math.floor(Math.sin(y / 3) * r * .3);
    block(y < 47 ? mid : near, a - r, y, 2 * r);
    for (let i = 0; i < 4; i++) block(random(2) ? mid : ink, a - r + random(2 * r), y, random(6));
  }
  for (const side of [-1, 1]) {
    for (let i = 0; i < w / 9; i++) {
      const a = x + side * (w * .22 + random(w * .3));
      pine(ink, a, 52, 15 + random(32));
    }
    pine(ink, x + side * (w * .43), 52, 58);
  }
  if (group === 'purple' || group === 'mint' && type !== 'quiet') {
    const a = x + 3;
    block(mid, a - 6, 20, 12, 10);
    block(ink, a - 5, 21, 11, 10);
    block(ink, a - 7, 31, 15, 14);
    block(ink, a - 4, 45, 4, 9);
    block(ink, a + 1, 45, 4, 9);
    block(light, a - 3, 26, 3);
    block(light, a + 3, 26, 3);
    block(near, a - 5, 32, 1, 11);
  } else if (type === 'sign') {
    block(ink, x - 2, 39, 5, 15);
    block(ink, x - 14, 26, 29, 17);
    block('#c48454', x - 13, 27, 27, 14);
    for (let i = 0; i < 3; i++) {
      block('#e5a969', x - 13, 27 + i * 5, 27);
      block('#65382d', x - 7 + random(4), 29 + i * 5, 11 + random(6));
    }
  } else if (type === 'steps' || type === 'mimic') {
    for (let i = 0; i < 4; i++) {
      const a = x + (i % 2 ? 2 : -4), b = 40 + i * 5;
      block(light, a, b, 2 + Math.floor(i / 2), 3);
      block(light, a, b + 4, 2);
    }
  }
  for (let i = 0; i < w / 4; i++) block(light, random(w), 35 + random(27));
}
