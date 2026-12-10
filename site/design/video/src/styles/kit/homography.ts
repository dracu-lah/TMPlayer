export type Pt = [number, number];
/** Screen corners in plate pixels: top left, top right, bottom right, bottom left. */
export type Quad = [Pt, Pt, Pt, Pt];

/** Solves the 8x8 system for the projective map that sends the w x h rectangle onto `q`. */
const solve = (w: number, h: number, q: Quad): number[] => {
  const src: Pt[] = [
    [0, 0],
    [w, 0],
    [w, h],
    [0, h],
  ];
  const a: number[][] = [];
  for (let i = 0; i < 4; i++) {
    const [x, y] = src[i];
    const [u, v] = q[i];
    a.push([x, y, 1, 0, 0, 0, -u * x, -u * y, u]);
    a.push([0, 0, 0, x, y, 1, -v * x, -v * y, v]);
  }
  for (let c = 0; c < 8; c++) {
    let p = c;
    for (let r = c + 1; r < 8; r++) if (Math.abs(a[r][c]) > Math.abs(a[p][c])) p = r;
    [a[c], a[p]] = [a[p], a[c]];
    for (let r = 0; r < 8; r++) {
      if (r === c) continue;
      const k = a[r][c] / a[c][c];
      for (let j = c; j < 9; j++) a[r][j] -= k * a[c][j];
    }
  }
  return a.map((row, i) => row[8] / row[i]);
};

/** CSS `matrix3d` (with transform-origin 0 0) that warps a w x h element onto the quad. */
export const matrix3d = (w: number, h: number, q: Quad): string => {
  const [h11, h12, h13, h21, h22, h23, h31, h32] = solve(w, h, q);
  return `matrix3d(${[h11, h21, 0, h31, h12, h22, 0, h32, 0, 0, 1, 0, h13, h23, 0, 1].join(",")})`;
};

/** Grows the quad about its centre, so the picture tucks under the bezel instead of leaving a grey rim. */
export const grow = (q: Quad, k: number): Quad => {
  const cx = (q[0][0] + q[1][0] + q[2][0] + q[3][0]) / 4;
  const cy = (q[0][1] + q[1][1] + q[2][1] + q[3][1]) / 4;
  return q.map(([x, y]) => [cx + (x - cx) * k, cy + (y - cy) * k]) as Quad;
};
