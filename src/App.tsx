"use client";

/*
 * Particle Agent: a faceless figure made of particles that shows what an AI
 * agent is doing: listening, thinking, reading, speaking and more.
 *
 * Plain WebGL, no 3D library. One component, no dependencies beyond React.
 * The head follows the cursor while the agent is idle and holds still in
 * every other state, so the state is what you see.
 */

import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from "react";
import {
  ArrowUp,
  AudioLines,
  Check,
  Copy,
  Hand,
  KeyRound,
  Keyboard,
  MessageSquareText,
  Mic,
  MicOff,
  PhoneOff,
  SlidersHorizontal,
  Sparkles,
  Trash2,
  Volume2,
  VolumeX,
  X,
} from "lucide-react";

/* ───────────────────────────── Shapes ───────────────────────────── */

interface Shape {
  pos: Float32Array;
  nor: Float32Array;
}

type Vec3 = [number, number, number];

/** Seeded, so every visit draws the same figure. */
function mulberry(seed: number) {
  let a = seed;
  return () => {
    a = (a + 0x6d2b79f5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const clamp01 = (x: number) => Math.min(1, Math.max(0, x));

/** Smoothstep; works with the edges in either order. */
function smooth(a: number, b: number, x: number) {
  const t = clamp01((x - a) / (b - a));
  return t * t * (3 - 2 * t);
}

/** A max() that rounds the crease where two profiles meet. */
function smoothMax(a: number, b: number, k: number) {
  const h = Math.max(k - Math.abs(a - b), 0) / k;
  return Math.max(a, b) + h * h * k * 0.25;
}

function normalize(v: Vec3): Vec3 {
  const l = Math.hypot(v[0], v[1], v[2]) || 1;
  return [v[0] / l, v[1] / l, v[2] / l];
}

function collect(count: number, each: (i: number) => [Vec3, Vec3]): Shape {
  const pos = new Float32Array(count * 3);
  const nor = new Float32Array(count * 3);
  for (let i = 0; i < count; i++) {
    const [p, n] = each(i);
    pos.set(p, i * 3);
    nor.set(n, i * 3);
  }
  return { pos, nor };
}

/* ───────────────────────────── Bust ───────────────────────────── */

const BUST_TOP = 1;
const BUST_BOTTOM = -1.1;
const BUST_LIFT = 0.05;

const NECK = 0.16;
const SHOULDER = 1.0;
const COLLAR = -0.1;

function section(y: number) {
  const t = (y - 0.5) / 0.5;
  let hx = 0;
  let hz = 0;
  if (Math.abs(t) < 1) {
    const c = Math.sqrt(1 - t * t);
    hx = 0.37 * c * (1 + 0.3 * t);
    hz = 0.42 * c * (1 + 0.2 * t);
  }

  let bx = 0;
  let bz = 0;
  if (y < 0.3) {
    const slope = NECK + (COLLAR - y) * 1.9;
    bx = -smoothMax(-smoothMax(NECK, slope, 0.16), -SHOULDER, 0.3);
    bz = NECK + 0.14 * smooth(COLLAR, COLLAR - 0.5, y);
  }

  return {
    rx: smoothMax(hx, bx, 0.03),
    rz: smoothMax(hz, bz, 0.03),
    cz: -0.03 + 0.07 * smooth(-0.1, 0.25, y),
    n: 2 + 0.6 * smooth(COLLAR - 0.05, COLLAR - 0.55, y),
  };
}

function bustPoint(y: number, theta: number): Vec3 {
  const { rx, rz, cz, n } = section(y);
  const c = Math.cos(theta);
  const s = Math.sin(theta);
  const e = 2 / n;
  return [
    rx * Math.sign(c) * Math.abs(c) ** e,
    y,
    cz + rz * Math.sign(s) * Math.abs(s) ** e,
  ];
}

function buildBust(count: number): Shape {
  const rand = mulberry(7);

  const STEPS = 600;
  const dy = (BUST_TOP - BUST_BOTTOM) / STEPS;
  const cdf = new Float32Array(STEPS);
  let total = 0;
  for (let i = 0; i < STEPS; i++) {
    const a = section(BUST_TOP - i * dy);
    const b = section(BUST_TOP - (i + 1) * dy);
    const girth = a.rx + a.rz + b.rx + b.rz;
    const slope = Math.hypot(dy, (b.rx + b.rz - a.rx - a.rz) / 2);
    total += girth * slope;
    cdf[i] = total;
  }

  const EPS = 0.004;

  return collect(count, () => {
    const pick = rand() * total;
    let lo = 0;
    let hi = STEPS - 1;
    while (lo < hi) {
      const mid = (lo + hi) >> 1;
      if (cdf[mid] < pick) lo = mid + 1;
      else hi = mid;
    }
    const y = BUST_TOP - (lo + rand()) * dy;

    const { rx, rz } = section(y);
    const big = Math.max(rx, rz) || 1;
    let theta = 0;
    for (let tries = 0; tries < 12; tries++) {
      theta = rand() * Math.PI * 2;
      const speed = Math.hypot(rx * Math.sin(theta), rz * Math.cos(theta));
      if (rand() * big <= speed) break;
    }

    const p = bustPoint(y, theta);

    const a = bustPoint(y, theta + EPS);
    const b = bustPoint(y, theta - EPS);
    const c = bustPoint(y + EPS, theta);
    const d = bustPoint(y - EPS, theta);
    const tu: Vec3 = [a[0] - b[0], a[1] - b[1], a[2] - b[2]];
    const tv: Vec3 = [c[0] - d[0], c[1] - d[1], c[2] - d[2]];
    let n = normalize([
      tu[1] * tv[2] - tu[2] * tv[1],
      tu[2] * tv[0] - tu[0] * tv[2],
      tu[0] * tv[1] - tu[1] * tv[0],
    ]);
    const out =
      p[0] * n[0] +
      (Math.max(0, y - 0.5) + 0.05) * n[1] +
      (p[2] - section(y).cz) * n[2];
    if (out < 0) n = [-n[0], -n[1], -n[2]];

    p[1] += BUST_LIFT;
    return [p, n];
  });
}

/* ───────────────────────────── Eyes ───────────────────────────── */

const EYE = {
  x: 0.15,
  y: BUST_LIFT + 0.47,
  halfWidth: 0.066,
  halfHeight: 0.02,
};

function buildEyes(count: number): Shape {
  const rand = mulberry(83);
  return collect(count, (i) => {
    const side = i % 2 === 0 ? 1 : -1;

    let u = 0;
    let v = 0;
    do {
      u = rand() * 2 - 1;
      v = rand() * 2 - 1;
    } while (Math.abs(v) > (1 - u * u) ** 0.7);

    const x = side * (EYE.x + u * EYE.halfWidth);
    const y = EYE.y + v * EYE.halfHeight + 0.012 * u;

    const { rx, rz, cz, n } = section(y - BUST_LIFT);
    const fx = Math.min(0.999, Math.abs(x) / rx);
    const depth = (1 - fx ** n) ** (1 / n);
    const z = cz + rz * depth + 0.006;

    return [[x, y, z], normalize([x / (rx * rx), 0, (rz * depth) / (rz * rz)])];
  });
}

/* ───────────────────────────── Engine ───────────────────────────── */

type FigureState =
  | "idle"
  | "listening"
  | "thinking"
  | "research"
  | "review"
  | "analyse"
  | "voice"
  | "reading"
  | "halo"
  | "speaking"
  | "error"
  | "asleep"
  | "streaming";

const HUG_CUT = -0.72;
const HUG_GAIN = 1;

const VERT = `
attribute vec3 aPos;
attribute vec3 aNor;
attribute vec3 aSeed;
attribute float aKind;
attribute vec3 aArm;

uniform vec2 uCenter;
uniform vec2 uScale;
uniform float uSize;
uniform float uTime;

uniform vec2 uBody;
uniform vec2 uHead;
uniform float uRoll;
uniform vec3 uPointer;
uniform vec2 uRipple;

uniform float uListen;
uniform float uThink;
uniform float uGrid;
uniform float uRows;
uniform float uBars;
uniform float uVoice;
uniform float uEyes;
uniform float uHalo;
uniform float uHaloStyle;
uniform float uSpeak;
uniform float uGlitch;
uniform float uSleep;
uniform float uShed;
uniform float uLevel;
uniform vec2 uMouth;

uniform vec4 uArmA0;
uniform vec4 uArmA1;
uniform vec4 uArmB0;
uniform vec4 uArmB1;
uniform vec4 uArmC0;
uniform vec4 uArmC1;
uniform vec4 uRect0;
uniform vec4 uRect1;
uniform vec4 uOcc;
uniform vec2 uOccOn;
uniform vec4 uHug;
uniform vec3 uHugOn;
uniform vec3 uHugFlow;
uniform float uPx;
uniform float uDpr;
uniform float uDensity;

varying float vAlpha;
varying vec3 vColor;

const float CAMERA = 5.0;
const float CHIN = ${BUST_LIFT.toFixed(3)};
const float HUG_CUT = ${HUG_CUT.toFixed(3)};
const float HUG_SINK = 0.3;
uniform float uHugGain;
const vec2 EYE = vec2(${EYE.x.toFixed(3)}, ${EYE.y.toFixed(3)});
const vec2 EYE_HALF = vec2(${EYE.halfWidth.toFixed(3)}, ${EYE.halfHeight.toFixed(3)});

float hash(float n) {
  return fract(sin(n * 12.9898) * 43758.5453);
}

vec2 roundRect(float s, vec4 r, float k) {
  vec2 c = vec2(r.x + r.z, r.y + r.w) * 0.5;
  vec2 h = max(vec2(r.z - r.x, r.y - r.w) * 0.5, vec2(0.0001));
  k = min(k, min(h.x, h.y));
  float sx = h.x - k;
  float sy = h.y - k;
  float arc = 1.5708 * k;
  float total = 4.0 * sx + 4.0 * sy + 4.0 * arc;
  float d = fract(s) * total;
  float e1 = sy;
  float e2 = e1 + arc;
  float e3 = e2 + 2.0 * sx;
  float e4 = e3 + arc;
  float e5 = e4 + 2.0 * sy;
  float e6 = e5 + arc;
  float e7 = e6 + 2.0 * sx;
  float e8 = e7 + arc;
  vec2 q = vec2(-h.x, -sy + d - e8);
  if (d < e1) q = vec2(-h.x, d);
  else if (d < e2) q = vec2(-sx, sy) + k * vec2(cos(3.1416 - (d - e1) / k), sin(3.1416 - (d - e1) / k));
  else if (d < e3) q = vec2(-sx + d - e2, h.y);
  else if (d < e4) q = vec2(sx, sy) + k * vec2(cos(1.5708 - (d - e3) / k), sin(1.5708 - (d - e3) / k));
  else if (d < e5) q = vec2(h.x, sy - (d - e4));
  else if (d < e6) q = vec2(sx, -sy) + k * vec2(cos(-(d - e5) / k), sin(-(d - e5) / k));
  else if (d < e7) q = vec2(sx - (d - e6), -h.y);
  else if (d < e8) q = vec2(-sx, -sy) + k * vec2(cos(-1.5708 - (d - e7) / k), sin(-1.5708 - (d - e7) / k));
  return c + q;
}

vec3 turn(vec3 v, vec2 by) {
  float cy = cos(by.x);
  float sy = sin(by.x);
  float cp = cos(by.y);
  float sp = sin(by.y);
  vec3 a = vec3(cy * v.x + sy * v.z, v.y, -sy * v.x + cy * v.z);
  return vec3(a.x, cp * a.y - sp * a.z, sp * a.y + cp * a.z);
}

void main() {
  vec3 n0 = normalize(aNor + 0.0001);

  float surface = 1.0 - step(0.5, aKind);
  float isEye = step(0.5, aKind) * (1.0 - step(1.5, aKind));
  float isRing = step(1.5, aKind) * (1.0 - step(2.5, aKind));
  float isTube = step(2.5, aKind) * (1.0 - step(3.5, aKind));
  float isHand = step(3.5, aKind);
  float isLimb = isTube + isHand;

  float hy = aPos.y - CHIN;
  float head = smoothstep(0.08, 0.26, hy);
  float front = smoothstep(0.0, 0.6, n0.z);
  float around = atan(aPos.x, aPos.z);

  float glow = 0.0;
  float lift = 0.0;

  // LISTENING
  glow += uListen * head * front * 0.16;

  // RIPPLE
  float reach = distance(aPos, vec3(0.0, CHIN + 0.5, 0.35));
  float ring = exp(-pow((reach - uRipple.x * 1.7) * 8.0, 2.0)) * exp(-uRipple.x * 2.2) * uRipple.y;
  glow += ring * 0.8;
  lift += ring * 0.05;

  // THINKING
  float band = floor(hy * 10.0);
  float speed = (hash(band) - 0.5) * 5.0;
  float streak = pow(0.5 + 0.5 * sin(around * 2.0 + uTime * speed + hash(band + 7.0) * 6.283), 5.0);
  float climb = pow(0.5 + 0.5 * sin(aPos.y * 7.0 - uTime * 4.5), 10.0);
  glow += uThink * mix(climb * 0.55, streak * 1.1, head);
  lift += uThink * head * streak * 0.035 * (0.5 + aSeed.z);

  // RESEARCH
  float lat = smoothstep(0.9, 1.0, abs(sin(hy * 22.0)));
  float lon = smoothstep(0.9, 1.0, abs(sin(around * 4.0 + uTime * 0.5)));
  glow += uGrid * max(lat, lon) * mix(0.35, 1.0, head) * 0.9;

  // REVIEW
  float row = floor(aPos.y * 14.0);
  float inked = step(fract(aPos.y * 14.0), 0.3) * step(0.12, hash(row + 3.0));
  float belowChin = CHIN - aPos.y;
  float pageHalf = max(
    0.4 * smoothstep(0.1, -0.05, belowChin),
    clamp(0.16 + (belowChin - 0.1) * 1.9, 0.2, 1.0)
  );
  float across = mix(aPos.x / (pageHalf * 1.8), around / 3.7, head) + 0.5;
  float text = inked * step(0.0, across) * step(across, 0.7 + 0.3 * hash(row));
  float page = mix(front, smoothstep(-0.45, 0.0, n0.z), head);
  float pass = min(fract(uTime * 0.28) / 0.6, 1.0);
  float beamY = 1.15 - pass * 2.4;
  float beam = exp(-pow((aPos.y - beamY) * 14.0, 2.0));
  float ink = mix(0.62, 0.34, head);
  glow += uRows * page * (text * smoothstep(beamY, beamY + 0.05, aPos.y) * ink + beam * 0.5);

  // ANALYSE
  float cell = aPos.x * 8.0 + 0.5;
  float level = -1.0 + (0.45 + 0.55 * (0.5 + 0.5 * sin(uTime * 1.6 + hash(floor(cell)) * 6.283))) * 2.0;
  float inColumn = step(0.18, fract(cell));
  float cap = exp(-pow((aPos.y - level) * 18.0, 2.0));
  glow += uBars * front * inColumn * (step(aPos.y, level) * 0.4 + cap * 0.9);

  // VOICE
  float heard = distance(vec3(abs(aPos.x), aPos.yz), vec3(0.34, CHIN + 0.5, 0.0));
  float spread = pow(0.5 + 0.5 * sin(heard * 26.0 - uTime * 6.0), 4.0) * exp(-heard * 0.9);
  float entry = exp(-heard * heard * 40.0);
  glow += uVoice * (spread * (1.1 + uLevel * 1.5) + entry * (0.4 + uLevel * 0.9));
  lift += uVoice * spread * uLevel * 0.08;

  // READING
  float blinkAt = fract(uTime * 0.23);
  float shut = smoothstep(0.0, 0.03, blinkAt) * (1.0 - smoothstep(0.03, 0.09, blinkAt));
  float open = uEyes * (1.0 - 0.93 * shut);
  float stop = floor(fract(uTime * 0.42) * 5.0) / 4.0;
  float gaze = (stop - 0.5) * 0.05 * uEyes;
  vec3 home = aPos;
  if (isEye > 0.5) {
    home.y = EYE.y + (home.y - EYE.y) * open;
    home.x += gaze;
  }
  float eyeSide = sign(aPos.x - gaze + 0.0001);
  vec2 fromEye = vec2(abs(aPos.x - gaze) - EYE.x, aPos.y - EYE.y);
  vec2 eyeSq = EYE_HALF * EYE_HALF;
  float halo = exp(-(fromEye.x * fromEye.x / (3.2 * eyeSq.x) + fromEye.y * fromEye.y / (10.0 * eyeSq.y)));
  float drawn = open * exp(-(fromEye.x * fromEye.x / (2.0 * eyeSq.x) + fromEye.y * fromEye.y / (4.4 * eyeSq.y))) * front * head * surface;
  float lineX = clamp(fromEye.x, -EYE_HALF.x * 0.8, EYE_HALF.x * 0.8);
  float outer = smoothstep(EYE.x - 1.7 * EYE_HALF.x, EYE.x - 0.9 * EYE_HALF.x, abs(aPos.x - gaze));
  float bridge = exp(-(aPos.x * aPos.x / (0.5 * EYE.x * EYE.x) + fromEye.y * fromEye.y / (14.0 * eyeSq.y)));
  home.x += eyeSide * (lineX - fromEye.x) * drawn * 0.55 * outer;
  home.y -= fromEye.y * drawn * 0.55 * outer;
  glow += drawn * 0.7 + open * (halo * 0.45 + bridge * 0.22) * front * head * surface;
  lift -= open * halo * outer * front * head * 0.03;
  vec2 inEye = vec2(abs(aPos.x) - EYE.x, aPos.y - EYE.y) / EYE_HALF;
  float core = exp(-(inEye.x * inEye.x * 1.1 + inEye.y * inEye.y * 2.6));

  // SPEAKING
  float spoken = step(0.0, uMouth.x);
  float babble = abs(sin(uTime * 7.0) * sin(uTime * 2.3 + 1.0)) * (0.6 + 0.4 * sin(uTime * 13.0));
  float mouthHalf = mix(0.21, 0.085 * mix(1.0, uMouth.y, 0.35), spoken);
  float mouthX = aPos.x / mouthHalf;
  float lips = max(0.0, 1.0 - abs(mouthX));
  float waveform = (0.01 + 0.075 * babble * abs(sin(aPos.x * 46.0 + uTime * 9.0))) * lips;
  float slit = (0.005 + 0.024 * max(uMouth.x, 0.0)) * max(0.0, 1.0 - mouthX * mouthX);
  float wave = mix(waveform, slit, spoken);
  float mouthY = abs(aPos.y - (CHIN + 0.3));
  glow += uSpeak * step(mouthY, wave) * front * surface * mix(1.3, 0.6, spoken);

  // ERROR
  float slice = floor(aPos.y * 16.0);
  float beat = floor(uTime * 7.0);
  float slip = (hash(slice + beat * 1.7) - 0.5) * step(0.72, hash(slice * 3.1 + beat));
  home.x += uGlitch * slip * 0.22 * surface;
  glow += uGlitch * abs(slip) * 0.9;

  // ASLEEP
  home *= 1.0 + uSleep * 0.012 * sin(uTime * 1.2);

  // STREAMING
  float leaving = uShed * step(aSeed.x, 0.32) * head * surface * smoothstep(0.1, 0.3, abs(aPos.x));
  float trip = fract(uTime * 0.25 + aSeed.y);
  home += leaving * 0.9 * vec3(
    sign(aPos.x) * trip * (0.5 + aSeed.z),
    trip * trip * 0.35 + (aSeed.z - 0.5) * trip * 0.3,
    (aSeed.x - 0.16) * trip
  );
  glow += leaving * (1.0 - trip) * 0.6;
  float fade = 1.0 - leaving * trip;

  // HALO
  float isDisc = step(0.5, uHaloStyle) * step(uHaloStyle, 1.5);
  float isComet = step(1.5, uHaloStyle) * step(uHaloStyle, 2.5);
  float isCrown = step(2.5, uHaloStyle);
  float ringTip = 0.22 - 0.02 * isDisc - 0.14 * isCrown;
  float ringSwing = uTime * (0.45 - 0.15 * isDisc - 0.2 * isComet - 0.15 * isCrown);
  vec3 ringAxis = vec3(sin(ringTip) * cos(ringSwing), cos(ringTip), sin(ringTip) * sin(ringSwing));
  vec3 ringU = normalize(cross(vec3(0.0, 1.0, 0.0), ringAxis));
  vec3 ringV = cross(ringAxis, ringU);
  vec3 ringC = vec3(0.0, CHIN + 1.17 + 0.04 * isDisc + 0.03 * isCrown + 0.015 * sin(uTime * 0.9), 0.0);
  float ringR = uHalo * (0.42 + 0.08 * isDisc - 0.15 * isCrown);
  float ringHalf = 0.016 + 0.08 * isDisc - 0.004 * isCrown;
  float cometSpeed = 0.32;

  vec3 fromRing = aPos - ringC;
  float off = dot(fromRing, ringAxis);
  vec3 inPlane = fromRing - off * ringAxis;
  float gap = max(abs(length(inPlane) - ringR) - ringHalf, 0.0);
  float shine = exp(-(gap * gap + off * off) / 0.03);
  float castTail = pow(fract(atan(dot(inPlane, ringV), dot(inPlane, ringU)) / 6.283 - uTime * cometSpeed), 2.5);
  glow += uHalo * surface * shine * mix(0.45, 1.3 * castTail, isComet);

  float trail = 0.0;
  if (isRing > 0.5) {
    float angle = aSeed.x * 6.283;
    float across = aSeed.y * 2.0 - 1.0;
    float run = fract(aSeed.x - uTime * cometSpeed);
    float tail = pow(run, 2.5);
    float width = ringHalf * mix(1.0, (0.25 + 1.5 * tail) * sqrt(smoothstep(1.0, 0.965, run)), isComet);
    float radius = ringR + uHalo * across * width;
    home = ringC
      + radius * (cos(angle) * ringU + sin(angle) * ringV)
      + ringAxis * (aSeed.z - 0.5) * 0.008;

    float body = 1.0 - across * across;
    float band = body * (0.7 + 0.2 * sin(angle - uTime * 1.1));
    float groove = smoothstep(-0.2, 0.3, sin(across * 11.0 + 1.0));
    float disc = (0.05 + 0.17 * groove) * (1.0 - 0.45 * aSeed.y) * smoothstep(1.0, 0.8, abs(across));
    float comet = body * (0.04 + 1.5 * tail);
    float crown = body * (0.8 + 0.15 * sin(uTime * 1.6));
    trail = uHalo * mix(mix(mix(band, disc, isDisc), comet, isComet), crown, isCrown);

    vec2 inHead = vec2(home.x / 0.48, (home.y - CHIN - 0.52) / 0.56);
    float hidden = smoothstep(0.02, -0.06, home.z) * smoothstep(1.0, 0.86, dot(inHead, inHead));
    trail *= (1.0 - hidden) * mix(0.55, 1.0, smoothstep(-0.3, 0.2, home.z));
  }

  // LIMBS
  float side = aArm.z;
  float sx = 1.0 - 2.0 * side;
  vec4 armA = mix(uArmA0, uArmA1, side);
  vec4 armB = mix(uArmB0, uArmB1, side);
  vec4 armC = mix(uArmC0, uArmC1, side);
  vec4 armR = mix(uRect0, uRect1, side);
  vec2 shoulder = turn(vec3(sx * 0.8, CHIN - 0.66, 0.0), uBody).xy;
  vec2 restHand = shoulder + vec2(sx * 0.12, -1.1);
  vec2 hand = mix(restHand, armA.xy, armA.z);
  vec2 limb = hand - shoulder;
  float reachLen = max(length(limb), 0.0001);
  vec2 outward = vec2(-limb.y, limb.x) / reachLen * sx;
  vec2 elbow = (shoulder + hand) * 0.5 + outward * mix(0.06, armA.w, armA.z) * reachLen;
  float along = aArm.x;
  vec2 spine = mix(mix(shoulder, elbow, along), mix(elbow, hand, along), along);
  vec2 heading = normalize(mix(elbow - shoulder, hand - elbow, along) + 0.00001);
  vec2 sideways = vec2(-heading.y, heading.x);
  float phi = aArm.y * 6.283;
  float girth = mix(0.075, 0.05, along);
  vec3 tubeP = vec3(spine + sideways * cos(phi) * girth, 0.05 + sin(phi) * girth);
  vec3 tubeN = vec3(sideways * cos(phi), sin(phi));

  vec3 knotDir = normalize(aSeed - 0.5 + 0.0001);
  vec3 knot = knotDir * 0.05 * pow(aArm.y, 0.33);
  vec2 handP = hand + knot.xy;
  float dusty = step(0.45, aSeed.x) * armC.x;
  float lineW = smoothstep(along * 0.5, along * 0.5 + 0.5, armB.z) * (1.0 - dusty);
  vec2 run = armB.xy - hand;
  vec2 runN = vec2(-run.y, run.x) / max(length(run), 0.0001);
  float glowGrain = step(aSeed.z, 0.25);
  vec2 lineP = hand + run * along + runN * (aArm.y - 0.5) * uPx * mix(2.2, 16.0, glowGrain);
  float ringW = smoothstep(along * 0.6, along * 0.6 + 0.4, armB.w);
  vec2 ringP = roundRect(along + 0.01 * sin(uTime * 0.6), armR, 10.0 * uPx)
    + (vec2(aArm.y, aSeed.z) - 0.5) * uPx * 4.0;
  float age = fract(uTime * 1.3 + aSeed.y * 5.0);
  vec2 puff = (vec2(aSeed.z, aArm.y) - 0.5) * 2.0;
  vec2 dustP = hand + (puff * 14.0 + vec2(-22.0, 12.0) * age) * age * uPx;
  vec2 extP = mix(mix(handP, lineP, lineW), ringP, ringW);
  extP = mix(extP, dustP, dusty);

  vec3 drift = vec3(
    sin(uTime * (0.5 + aSeed.x) + aSeed.y * 6.283),
    cos(uTime * (0.4 + aSeed.y) + aSeed.z * 6.283),
    sin(uTime * (0.45 + aSeed.z) + aSeed.x * 6.283)
  );
  vec3 p = home + (drift * 0.007 + n0 * lift) * surface;

  float bend = smoothstep(-0.05, 0.3, hy);
  vec3 pivot = vec3(0.0, CHIN + 0.02, 0.0);
  p = turn(p - pivot, uHead * bend);
  vec3 n = turn(n0, uHead * bend);
  float cr = cos(uRoll * bend);
  float sr = sin(uRoll * bend);
  p = vec3(cr * p.x - sr * p.y, sr * p.x + cr * p.y, p.z) + pivot;
  n = vec3(cr * n.x - sr * n.y, sr * n.x + cr * n.y, n.z);
  p = turn(p, uBody);
  n = turn(n, uBody);

  vec3 limbP = mix(tubeP + vec3(drift.xy * 0.004, 0.0), vec3(extP, knot.z * (1.0 - max(lineW, ringW))), isHand) + aPos;
  p = mix(p, limbP, isLimb);
  n = mix(n, mix(tubeN, knotDir, isHand), isLimb);

  const float FILLET_X = 0.4;
  const float FILLET_Y = 0.26;
  const float BUST_HALF = 1.1;
  float filletU = clamp(1.0 - (p.y - HUG_CUT) / FILLET_Y, 0.0, 1.0);
  float flare = FILLET_X * (1.0 - sqrt(1.0 - filletU * filletU));
  p.x *= 1.0 + flare / BUST_HALF * surface * (1.0 - isLimb) * uHugOn.x;

  float persp = CAMERA / (CAMERA - p.z);
  vec2 screen = p.xy * persp;

  float hugPick = fract(aSeed.x * 17.3 + aSeed.y * 5.1);
  float hugGrain = surface * max(step(aPos.y, HUG_CUT - HUG_SINK), step(hugPick, 0.26));
  vec2 hugMid = vec2(uHug.x + uHug.z, uHug.y + uHug.w) * 0.5;
  vec2 hugHalf = max(vec2(uHug.z - uHug.x, uHug.y - uHug.w) * 0.5, vec2(0.0001));
  float hugK = min(uHugFlow.z, min(hugHalf.x, hugHalf.y));
  float hugPer = 4.0 * (hugHalf.x - hugK) + 4.0 * (hugHalf.y - hugK) + 6.2832 * hugK;
  float hugTop = ((hugHalf.y - hugK) + 1.5708 * hugK + (hugHalf.x - hugK)) / hugPer;
  float hugTurn = fract(aSeed.y * 3.7 + aSeed.z);
  float hugGo = clamp(uHugOn.x * 1.6 - hugTurn * 0.6, 0.0, 1.0);
  float hugSide = mix(-1.0, 1.0, step(0.0, aPos.x));
  float hugFrom = clamp(abs(aPos.x) / (hugPer * 0.5), 0.0, 1.0);
  float hugTo = fract(abs(aSeed.x - 0.5) * 2.0 + uHugFlow.y * 0.016);
  float hugFar = mix(hugFrom, hugTo, smoothstep(0.25, 1.0, hugGo));
  float hugW = hugGrain * smoothstep(0.0, 0.3, hugGo);
  float hugSoft = step(aSeed.z, 0.4);
  vec2 hugJit = vec2(sin(aSeed.y * 91.7), cos(aSeed.y * 57.3)) * fract(aSeed.z * 7.31);
  vec2 hugP = roundRect(hugTop + hugSide * hugFar * 0.5, uHug, uHugFlow.z);
  vec2 hugQ = (hugP - hugMid) / hugHalf;
  float hugUpright = step(abs(hugQ.y), abs(hugQ.x));
  vec2 hugIn = -mix(vec2(0.0, sign(hugQ.y)), vec2(sign(hugQ.x), 0.0), hugUpright);
  hugIn *= mix(1.0, 0.0, (1.0 - hugUpright) * step(0.0, hugQ.y));
  float hugDeep = fract(aSeed.z * 23.7);
  hugDeep *= hugDeep;
  hugP += (hugJit * mix(1.4, mix(3.5, 7.0, uHugFlow.x), hugSoft) + drift.xy * 1.2 * uHugFlow.x
    + hugIn * hugSoft * hugDeep * mix(16.0, 24.0, uHugFlow.x)) * uPx;
  float scanW = uHugOn.y * step(0.84, aSeed.z);
  float scanWake = step(aSeed.y, 0.45) * fract(aSeed.y * 13.7);
  vec2 scanP = vec2(mix(uHug.x, uHug.z, fract(aSeed.x * 3.0 + aSeed.y)), uHugOn.z)
    + vec2(0.0, (hugJit.y * 1.2 + scanWake * 30.0) * uPx);
  hugP = mix(hugP, scanP, scanW);
  screen = mix(screen, hugP, hugW);

  // POINTER
  vec2 away = screen - uPointer.xy;
  float near = exp(-dot(away, away) * 14.0) * uPointer.z * (1.0 - isLimb);
  screen += normalize(away + 0.0001) * near * 0.09;

  gl_Position = vec4(uCenter + screen * uScale, 0.0, 1.0);

  // LIGHTING
  vec3 toCamera = normalize(vec3(-p.xy, CAMERA - p.z));
  float facing = dot(n, toCamera);
  float rim = pow(1.0 - clamp(abs(facing), 0.0, 1.0), 2.4);
  float key = max(dot(n, normalize(vec3(-0.5, 0.8, 0.55))), 0.0);
  float bounce = max(dot(n, normalize(vec3(0.0, -0.85, 0.5))), 0.0);
  float light = 0.07 + 0.45 * key * key + 1.1 * rim + 0.7 * pow(bounce, 3.0);
  light *= 1.0 - 0.3 * max(max(uGrid, uRows), max(uBars, max(uThink, max(uVoice, uEyes))));
  light += glow + near * 0.45;
  light = mix(light, 0.8 * open * core, isEye);
  light *= mix(1.0, 0.3 + 0.14 * sin(uTime * 1.2), uSleep);
  light *= fade;
  light *= mix(0.1, 1.0, smoothstep(-0.2, 0.15, facing));

  float hemY = mix(aPos.y, mix(tubeP.y, hand.y, isHand), isLimb);
  float hem = smoothstep(-1.0, -0.3, hemY);
  hem = mix(hem, smoothstep(-0.92, -0.62, hemY), uRows);
  float heldDepth = (HUG_CUT - p.y) / HUG_SINK;
  float heldOval = length(vec2(p.x / (BUST_HALF + FILLET_X), max(heldDepth, 0.0)));
  float heldHem = mix(mix(0.6, 1.0, smoothstep(HUG_CUT, HUG_CUT + 0.3, hemY)),
    0.6 * (1.0 - smoothstep(0.15, 1.0, heldOval)), step(0.0, heldDepth));
  hem = mix(hem, max(hem * step(heldDepth, 0.0), heldHem), uHugOn.x * surface);
  float reaching = smoothstep(0.0, 0.25, armA.z);
  light *= mix(hem, mix(hem, 1.0, armA.z) * reaching, isLimb);
  light *= 0.85 + 0.15 * sin(uTime * 1.3 + aSeed.x * 40.0);
  light = mix(light, trail, isRing);
  light *= mix(uDensity, 1.0, isHand);
  float lineLight = mix(0.85, 0.16, glowGrain);
  float ringLight = 0.42 + 0.2 * sin(uTime * 2.2 + along * 18.0);
  float handLight = mix(light * 0.22, mix(lineLight, ringLight, ringW), max(lineW, ringW));
  handLight = mix(handLight, (1.0 - age) * 0.75, dusty);
  light = mix(light, handLight, isHand);

  float hugDense = clamp(hugPer / uPx / 2400.0, 0.3, 1.8) * uHugGain;
  float hugLight = (0.3 + 0.18 * uHugFlow.x * sin(hugFar * 16.0 - uHugFlow.y * 2.2)) * mix(1.0, 0.3 * (1.0 - hugDeep), hugSoft) * hugDense;
  hugLight *= mix(1.0, smoothstep(0.0, 0.05, hugTo) * smoothstep(1.0, 0.95, hugTo), uHugFlow.x);
  hugLight = mix(0.5, hugLight, smoothstep(0.5, 1.0, hugGo));
  hugLight = mix(hugLight, mix(0.5, 0.16 * (1.0 - scanWake), step(0.001, scanWake)), scanW);
  float hugUnder = (1.0 - hugUpright) * step(0.0, hugQ.y)
    * smoothstep(BUST_HALF + FILLET_X + 0.1, BUST_HALF - 0.1, abs(hugP.x)) * (1.0 - scanW);
  hugLight *= 1.0 - 0.85 * hugUnder;
  light = mix(light, hugLight, hugW);

  float inside = step(uOcc.x, screen.x) * step(screen.x, uOcc.z) * step(uOcc.w, screen.y) * step(screen.y, uOcc.y);
  vec4 core4 = uOcc + vec4(uOccOn.y, -uOccOn.y, -uOccOn.y, uOccOn.y);
  float deep = step(core4.x, screen.x) * step(screen.x, core4.z) * step(core4.w, screen.y) * step(screen.y, core4.y);
  light *= 1.0 - mix(inside * uOccOn.x * (1.0 - hugW), deep * armC.z, isLimb);

  vColor = mix(vec3(1.0), vec3(1.0, 0.72, 0.44), armC.y * isHand);

  float bodySize = max(1.0, uSize * (0.8 + 0.7 * light) * persp * (0.75 + 0.5 * aSeed.y) * (1.0 + isRing * (1.0 + 3.0 * isDisc)));
  float fxSize = uDpr * (1.0 + 0.8 * aSeed.y);
  gl_PointSize = mix(bodySize, max(bodySize, fxSize), isHand * max(max(lineW, ringW), dusty));
  gl_PointSize = mix(gl_PointSize, fxSize, hugW);
  vAlpha = clamp(light, 0.0, 1.0);
}
`;

const FRAG = `
precision mediump float;
varying float vAlpha;
varying vec3 vColor;

void main() {
  float d = length(gl_PointCoord - 0.5);
  float a = smoothstep(0.5, 0.25, d) * vAlpha;
  gl_FragColor = vec4(vColor * a, a);
}
`;

const PATTERNS = {
  listening: "uListen",
  thinking: "uThink",
  research: "uGrid",
  review: "uRows",
  analyse: "uBars",
  voice: "uVoice",
  reading: "uEyes",
  halo: "uHalo",
  speaking: "uSpeak",
  error: "uGlitch",
  asleep: "uSleep",
  streaming: "uShed",
} as const;

type PatternState = keyof typeof PATTERNS;

const POSE: Partial<
  Record<FigureState, { yaw: number; pitch: number; roll: number; follow: number }>
> = {
  listening: { yaw: 0, pitch: 0.16, roll: 0, follow: 0.5 },
  thinking: { yaw: 0.34, pitch: -0.16, roll: 0, follow: 0.15 },
  voice: { yaw: 0, pitch: 0.05, roll: 0.12, follow: 0.2 },
  reading: { yaw: 0, pitch: 0.1, roll: 0, follow: 0.45 },
  halo: { yaw: 0, pitch: -0.06, roll: 0, follow: 0.6 },
  error: { yaw: 0, pitch: 0.04, roll: -0.1, follow: 0.3 },
  asleep: { yaw: 0, pitch: 0.34, roll: 0.1, follow: 0 },
  streaming: { yaw: 0.25, pitch: -0.04, roll: 0, follow: 0.3 },
};
const REST = { yaw: 0, pitch: 0, roll: 0, follow: 1 };

interface FigureEngine {
  setState(state: FigureState): void;
  ripple(strength: number): void;
  setHaloStyle(index: number): void;
  pulse(): void;
  refresh(): void;
  setFrame(width: number, height: number, cx: number, cy: number, unit: number): void;
  destroy(): void;
}

interface PointerState {
  x: number;
  y: number;
  on: boolean;
}

interface Rig {
  x: number;
  y: number;
  u: number;
  yaw: number;
  pitch: number;
  roll: number;
  occL: number;
  occT: number;
  occR: number;
  occB: number;
  occOn: number;
  occInset: number;
  hug: number;
  hugL: number;
  hugT: number;
  hugR: number;
  hugB: number;
  hugScan: number;
  hugScanY: number;
  hugFlow: number;
  hugRad: number;
  rReach: number;
  rHx: number;
  rHy: number;
  rBend: number;
  rEx: number;
  rEy: number;
  rLine: number;
  rRing: number;
  rRectL: number;
  rRectT: number;
  rRectR: number;
  rRectB: number;
  rDust: number;
  rWarm: number;
  rOcclude: number;
  lReach: number;
  lHx: number;
  lHy: number;
  lBend: number;
  lEx: number;
  lEy: number;
  lLine: number;
  lRing: number;
  lRectL: number;
  lRectT: number;
  lRectR: number;
  lRectB: number;
  lDust: number;
  lWarm: number;
  lOcclude: number;
}

interface MouthShape {
  open: number;
  wide: number;
}

interface Options {
  reduced: boolean;
  pointer: { readonly current: PointerState };
  level: { readonly current: number };
  mouth?: { readonly current: MouthShape | null };
  rig?: { readonly current: Rig | null };
}

function compile(gl: WebGLRenderingContext, type: number, source: string) {
  const shader = gl.createShader(type);
  if (!shader) return null;
  gl.shaderSource(shader, source);
  gl.compileShader(shader);
  return gl.getShaderParameter(shader, gl.COMPILE_STATUS) ? shader : null;
}

const clamp = (x: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, x));

function createFigure(
  canvas: HTMLCanvasElement,
  { reduced, pointer, level, rig, mouth }: Options,
): FigureEngine | null {
  const gl = canvas.getContext("webgl", {
    alpha: true,
    antialias: false,
    premultipliedAlpha: true,
  });
  if (!gl) return null;

  const vert = compile(gl, gl.VERTEX_SHADER, VERT);
  const frag = compile(gl, gl.FRAGMENT_SHADER, FRAG);
  const program = gl.createProgram();
  if (!vert || !frag || !program) return null;
  gl.attachShader(program, vert);
  gl.attachShader(program, frag);
  gl.linkProgram(program);
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) return null;
  gl.useProgram(program);

  const surface = window.innerWidth < 640 ? 30000 : 70000;
  const eyes = 2400;
  const rings = 18000;
  const tube = 3600;
  const handGrains = 5000;
  const limbs = 2 * (tube + handGrains);
  const count = surface + eyes + rings + limbs;
  const limbStart = surface + eyes + rings;

  const bust = buildBust(surface);
  const eyeShape = buildEyes(eyes);
  const target = {
    pos: new Float32Array(count * 3),
    nor: new Float32Array(count * 3),
  };
  target.pos.set(bust.pos);
  target.pos.set(eyeShape.pos, surface * 3);
  target.nor.set(bust.nor);
  target.nor.set(eyeShape.nor, surface * 3);
  for (let i = surface + eyes; i < limbStart; i++) {
    target.pos[i * 3 + 1] = BUST_LIFT + 0.86;
    target.nor[i * 3 + 1] = 1;
  }
  const kind = new Float32Array(count);
  kind.fill(1, surface, surface + eyes);
  kind.fill(2, surface + eyes, limbStart);

  const arm = new Float32Array(count * 3);
  for (let side = 0; side < 2; side++) {
    const base = limbStart + side * (tube + handGrains);
    for (let i = 0; i < tube + handGrains; i++) {
      const at = base + i;
      const isHand = i >= tube;
      kind[at] = isHand ? 4 : 3;
      arm[at * 3] = isHand ? (i - tube + Math.random()) / handGrains : Math.random();
      arm[at * 3 + 1] = Math.random();
      arm[at * 3 + 2] = side;
      const a = Math.random() * Math.PI * 2;
      target.nor[at * 3] = Math.cos(a);
      target.nor[at * 3 + 1] = Math.sin(a);
    }
  }

  const pos = new Float32Array(count * 3);
  const nor = new Float32Array(count * 3);
  const vel = new Float32Array(count * 3);
  const stiff = new Float32Array(count);
  const seed = new Float32Array(count * 3);

  for (let i = 0; i < count; i++) {
    stiff[i] = 14 + Math.random() * 26;
    for (let k = 0; k < 3; k++) seed[i * 3 + k] = Math.random();
  }

  nor.set(target.nor);
  if (reduced) {
    pos.set(target.pos);
  } else {
    for (let i = 0; i < count * 3; i++) pos[i] = (Math.random() - 0.5) * 6;
  }

  const attribute = (name: string, data: Float32Array, usage: number, size = 3) => {
    const buffer = gl.createBuffer();
    const location = gl.getAttribLocation(program, name);
    gl.bindBuffer(gl.ARRAY_BUFFER, buffer);
    gl.bufferData(gl.ARRAY_BUFFER, data, usage);
    gl.enableVertexAttribArray(location);
    gl.vertexAttribPointer(location, size, gl.FLOAT, false, 0, 0);
    return buffer;
  };
  const posBuffer = attribute("aPos", pos, gl.DYNAMIC_DRAW);
  attribute("aNor", nor, gl.STATIC_DRAW);
  attribute("aSeed", seed, gl.STATIC_DRAW);
  attribute("aKind", kind, gl.STATIC_DRAW, 1);
  attribute("aArm", arm, gl.STATIC_DRAW);

  const uniform = (name: string) => gl.getUniformLocation(program, name);
  const uCenter = uniform("uCenter");
  const uScale = uniform("uScale");
  const uSize = uniform("uSize");
  const uTime = uniform("uTime");
  const uBody = uniform("uBody");
  const uHead = uniform("uHead");
  const uRoll = uniform("uRoll");
  const uPointer = uniform("uPointer");
  const uRipple = uniform("uRipple");
  const uLevel = uniform("uLevel");
  const uMouth = uniform("uMouth");
  const uHaloStyle = uniform("uHaloStyle");
  const uArm = [
    "uArmA0",
    "uArmA1",
    "uArmB0",
    "uArmB1",
    "uArmC0",
    "uArmC1",
    "uRect0",
    "uRect1",
  ].map(uniform);
  const uOcc = uniform("uOcc");
  const uOccOn = uniform("uOccOn");
  const uHug = uniform("uHug");
  const uHugOn = uniform("uHugOn");
  const uHugFlow = uniform("uHugFlow");
  let hugPhase = 0;
  const uHugGain = uniform("uHugGain");
  const uPx = uniform("uPx");
  const uDpr = uniform("uDpr");
  const uDensity = uniform("uDensity");
  const patternNames = Object.keys(PATTERNS) as PatternState[];
  const patternUniforms = patternNames.map((name) => uniform(PATTERNS[name]));
  const weights = patternNames.map(() => 0);

  gl.disable(gl.DEPTH_TEST);
  gl.enable(gl.BLEND);
  gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
  gl.clearColor(0, 0, 0, 0);

  let state: FigureState = "idle";
  let frame = { width: 0, height: 0, cx: 0, cy: 0, unit: 100 };
  let dpr = 1;
  let time = 0;

  let headYaw = 0;
  let headPitch = 0;
  let headRoll = 0;
  let follow = 1;
  let lookX = 0;
  let lookY = 0;
  let pointerX = 0;
  let pointerY = 0;
  let presence = 0;
  let rippleAge = 100;
  let rippleStrength = 0;
  let loud = 0;

  const step = (dt: number) => {
    const damp = Math.exp(-dt * 7);
    const tp = target.pos;
    for (let i = 0; i < count; i++) {
      const k = stiff[i] * dt;
      for (let j = i * 3, end = j + 3; j < end; j++) {
        const v = (vel[j] + (tp[j] - pos[j]) * k) * damp;
        vel[j] = v;
        pos[j] += v * dt;
      }
    }

    const ease = Math.min(1, dt * 2.6);
    patternNames.forEach((name, i) => {
      weights[i] += ((state === name ? 1 : 0) - weights[i]) * ease;
    });
    const pose = POSE[state] ?? REST;
    headYaw += (pose.yaw - headYaw) * ease;
    headPitch += (pose.pitch - headPitch) * ease;
    headRoll += (pose.roll - headRoll) * ease;
    follow += (pose.follow - follow) * ease;

    const heard = state === "voice" ? clamp(level.current, 0, 1) : 0;
    loud += (heard - loud) * Math.min(1, dt * (heard > loud ? 20 : 6));

    const { x, y, on } = pointer.current;
    const rect = canvas.getBoundingClientRect();
    const ux = (x - rect.left - frame.cx) / frame.unit;
    const uy = -(y - rect.top - frame.cy) / frame.unit;
    presence += ((on ? 1 : 0) - presence) * Math.min(1, dt * 5);
    if (on) {
      const quick = Math.min(1, dt * 12);
      pointerX += (ux - pointerX) * quick;
      pointerY += (uy - pointerY) * quick;
    }
    const lazy = Math.min(1, dt * 3);
    lookX += ((on ? clamp(ux / 3.5, -1, 1) : 0) - lookX) * lazy;
    lookY += ((on ? clamp(-uy / 3, -1, 1) : 0) - lookY) * lazy;

    rippleAge += dt;
  };

  const place = () => {
    const r = rig?.current;
    if (r) {
      frame.cx = r.x;
      frame.cy = r.y;
      frame.unit = Math.max(1, r.u);
    }
    const { width, height, cx, cy, unit } = frame;
    gl.uniform2f(uCenter, (cx / width) * 2 - 1, 1 - (cy / height) * 2);
    gl.uniform2f(uScale, (unit * 2) / width, (unit * 2) / height);
    gl.uniform1f(uSize, Math.max(1, unit * 0.0052) * dpr);
    gl.uniform1f(uPx, 1 / unit);
    gl.uniform1f(uDpr, dpr);
    gl.uniform1f(uDensity, clamp((unit / 150) ** 0.9, 0.16, 1));

    const ux = (px: number) => (px - cx) / unit;
    const uy = (py: number) => -(py - cy) / unit;
    if (!r) {
      for (const location of uArm) gl.uniform4f(location, 0, 0, 0, 0);
      gl.uniform2f(uOccOn, 0, 0);
      gl.uniform3f(uHugOn, 0, 0, 0);
      gl.uniform3f(uHugFlow, 0, 0, 14 / unit);
      return;
    }
    (["r", "l"] as const).forEach((p, i) => {
      const v = (k: string) => (r as unknown as Record<string, number>)[p + k] ?? 0;
      gl.uniform4f(uArm[i], ux(v("Hx")), uy(v("Hy")), v("Reach"), v("Bend"));
      gl.uniform4f(uArm[2 + i], ux(v("Ex")), uy(v("Ey")), v("Line"), v("Ring"));
      gl.uniform4f(uArm[4 + i], v("Dust"), v("Warm"), v("Occlude"), 0);
      gl.uniform4f(
        uArm[6 + i],
        ux(v("RectL")),
        uy(v("RectT")),
        ux(v("RectR")),
        uy(v("RectB")),
      );
    });
    gl.uniform4f(uOcc, ux(r.occL), uy(r.occT), ux(r.occR), uy(r.occB));
    gl.uniform2f(uOccOn, r.occOn, r.occInset / unit);
    gl.uniform4f(uHug, ux(r.hugL), uy(r.hugT), ux(r.hugR), uy(r.hugB));
    gl.uniform3f(uHugOn, r.hug, r.hugScan, uy(r.hugScanY));
    gl.uniform3f(uHugFlow, r.hugFlow ?? 0, hugPhase, (r.hugRad ?? 14) / unit);
    gl.uniform1f(uHugGain, HUG_GAIN);
  };

  const draw = () => {
    if (!frame.width) return;
    gl.clear(gl.COLOR_BUFFER_BIT);
    place();
    gl.uniform1f(uTime, time);
    const r = rig?.current;
    gl.uniform2f(
      uHead,
      headYaw + lookX * 0.5 * follow + (r?.yaw ?? 0),
      headPitch + lookY * 0.24 * follow + (r?.pitch ?? 0),
    );
    gl.uniform2f(
      uBody,
      lookX * 0.12 * follow + Math.sin(time * 0.4) * 0.05,
      lookY * 0.05 * follow + Math.sin(time * 0.31) * 0.02,
    );
    gl.uniform1f(uRoll, headRoll + (r?.roll ?? 0));
    gl.uniform1f(uLevel, loud);
    const lipsNow = mouth?.current;
    gl.uniform2f(
      uMouth,
      lipsNow ? clamp(lipsNow.open, 0, 1) : -1,
      lipsNow ? lipsNow.wide : 1,
    );
    gl.uniform3f(uPointer, pointerX, pointerY, presence);
    gl.uniform2f(uRipple, rippleAge, rippleStrength);
    patternUniforms.forEach((location, i) => gl.uniform1f(location, weights[i]));
    gl.bindBuffer(gl.ARRAY_BUFFER, posBuffer);
    gl.bufferSubData(gl.ARRAY_BUFFER, 0, pos);
    gl.drawArrays(gl.POINTS, 0, count);
  };

  let raf = 0;
  let last = 0;
  const tick = (now: number) => {
    const dt = Math.min(0.033, (now - last) / 1000);
    last = now;
    time += dt;
    hugPhase += dt * clamp(rig?.current?.hugFlow ?? 0, 0, 1);
    step(dt);
    draw();
    raf = requestAnimationFrame(tick);
  };
  const start = () => {
    if (raf || reduced) return;
    last = performance.now();
    raf = requestAnimationFrame(tick);
  };
  const stop = () => {
    cancelAnimationFrame(raf);
    raf = 0;
  };
  const watcher = new IntersectionObserver(([entry]) =>
    entry.isIntersecting ? start() : stop(),
  );
  watcher.observe(canvas);

  return {
    setState(next) {
      state = next;
      if (!reduced) return;
      patternNames.forEach((name, i) => (weights[i] = next === name ? 1 : 0));
      const pose = POSE[next] ?? REST;
      headYaw = pose.yaw;
      headPitch = pose.pitch;
      headRoll = pose.roll;
      draw();
    },

    setHaloStyle(index) {
      gl.uniform1f(uHaloStyle, index);
      if (reduced) draw();
    },

    ripple(strength) {
      if (reduced) return;
      rippleAge = 0;
      rippleStrength = strength;
    },

    refresh() {
      draw();
    },

    pulse() {
      if (reduced) return;
      const tn = target.nor;
      for (let i = 0; i < count; i++) {
        const kick = 0.5 + Math.random() * 1.1;
        for (let j = i * 3, end = j + 3; j < end; j++) vel[j] += tn[j] * kick;
      }
    },

    setFrame(width, height, cx, cy, unit) {
      dpr = Math.min(window.devicePixelRatio || 1, 2);
      const w = Math.max(1, Math.round(width * dpr));
      const h = Math.max(1, Math.round(height * dpr));
      if (canvas.width !== w || canvas.height !== h) {
        canvas.width = w;
        canvas.height = h;
        gl.viewport(0, 0, w, h);
      }
      frame = { width, height, cx, cy, unit };
      if (reduced) draw();
    },

    destroy() {
      stop();
      watcher.disconnect();
    },
  };
}

/* ───────────────────────────── React ───────────────────────────── */

const REDUCED_QUERY = "(prefers-reduced-motion: reduce)";

function subscribeReduced(onChange: () => void) {
  const query = window.matchMedia(REDUCED_QUERY);
  query.addEventListener("change", onChange);
  return () => query.removeEventListener("change", onChange);
}

function useReducedMotion(): boolean {
  return useSyncExternalStore(
    subscribeReduced,
    () => window.matchMedia(REDUCED_QUERY).matches,
    () => false,
  );
}

export type ParticleAgentState = Exclude<FigureState, "halo">;

export const PARTICLE_AGENT_STATES: {
  id: ParticleAgentState;
  label: string;
  note: string;
}[] = [
  { id: "idle", label: "Idle", note: "At rest. Looks at the cursor; particles part around it." },
  { id: "listening", label: "Listening", note: "Head dips forward and the face brightens, as if leaning in." },
  { id: "thinking", label: "Thinking", note: "Looks up and away. Bands of light circle the head; waves climb the body." },
  { id: "voice", label: "Voice", note: "Rings spread from both ears, pulsing with the voice (the `level` prop)." },
  { id: "research", label: "Research", note: "A turning grid of latitude and longitude." },
  { id: "review", label: "Review", note: "A beam sweeps down the face, leaving lines of text behind it." },
  { id: "analyse", label: "Analyse", note: "Columns rise and fall through the chest." },
  { id: "reading", label: "Reading", note: "Two eyes open, blink, and flick along a line of text." },
  { id: "speaking", label: "Speaking", note: "A voice line where a mouth would be, opening into a waveform as it talks." },
  { id: "streaming", label: "Streaming", note: "Particles keep leaving both sides of the head and fading out." },
  { id: "error", label: "Error", note: "Slices of the figure slip sideways and flare." },
  { id: "asleep", label: "Asleep", note: "Head dropped, light almost out, breathing slowly." },
];

const UNITS_PER_SLOT = 2.25;

export interface ParticleAgentProps {
  state?: ParticleAgentState;
  level?: number;
  followCursor?: boolean;
  className?: string;
  mouthRef?: { readonly current: MouthShape | null };
  onEngineReady?: (engine: FigureEngine | null) => void;
}

export function ParticleAgent({
  state = "idle",
  level,
  followCursor = true,
  className,
  mouthRef,
  onEngineReady,
}: ParticleAgentProps) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const slot = useRef<HTMLDivElement>(null);
  const engine = useRef<FigureEngine | null>(null);
  const pointer = useRef<PointerState>({ x: 0, y: 0, on: false });
  const loudness = useRef(0);
  const reduced = useReducedMotion();

  useEffect(() => {
    const el = canvas.current;
    const home = slot.current;
    if (!el || !home) return;
    const figure = createFigure(el, {
      reduced,
      pointer,
      level: loudness,
      mouth: mouthRef,
    });
    if (!figure) return;
    engine.current = figure;
    onEngineReady?.(figure);

    const measure = () => {
      const c = el.getBoundingClientRect();
      const s = home.getBoundingClientRect();
      if (!c.width || !c.height) return;
      const unit = Math.min(s.height / UNITS_PER_SLOT, s.width / 2.15);
      figure.setFrame(
        c.width,
        c.height,
        s.left - c.left + s.width / 2,
        s.top - c.top + s.height / 2,
        unit,
      );
    };
    const observer = new ResizeObserver(measure);
    observer.observe(el);
    observer.observe(home);
    measure();

    return () => {
      observer.disconnect();
      figure.destroy();
      engine.current = null;
      onEngineReady?.(null);
    };
  }, [reduced, mouthRef, onEngineReady]);

  useEffect(() => {
    engine.current?.setState(state);
  }, [state, reduced]);

  useEffect(() => {
    if (state !== "voice") {
      loudness.current = 0;
      return;
    }
    if (level !== undefined) {
      loudness.current = level;
      return;
    }
    let raf = 0;
    const start = performance.now();
    const tick = (now: number) => {
      const t = (now - start) / 1000;
      const phrase = Math.max(0, Math.sin(t * 1.3)) ** 0.4;
      const syllable = 0.5 + 0.5 * Math.sin(t * 17 + Math.sin(t * 5.3) * 2);
      loudness.current = 0.12 + 0.55 * phrase * syllable;
      raf = requestAnimationFrame(tick);
    };
    raf = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(raf);
  }, [state, level]);

  const resting = followCursor && state === "idle";
  useEffect(() => {
    if (!resting) pointer.current = { ...pointer.current, on: false };
  }, [resting]);

  const updatePointer = (clientX: number, clientY: number) => {
    pointer.current = { x: clientX, y: clientY, on: resting };
  };

  const clearPointer = () => {
    pointer.current = { ...pointer.current, on: false };
  };

  return (
    <div
      className={`touch-none select-none overflow-hidden ${className ?? "relative h-[560px] w-full bg-black"}`}
      onPointerDown={(event) => {
        if (!resting) return;
        updatePointer(event.clientX, event.clientY);
      }}
      onPointerMove={(event) => {
        if (!resting) return;
        if (event.pointerType === "touch" && event.buttons === 0 && event.pressure === 0) return;
        updatePointer(event.clientX, event.clientY);
      }}
      onPointerUp={(event) => {
        if (event.pointerType === "touch") clearPointer();
      }}
      onPointerCancel={clearPointer}
      onPointerLeave={clearPointer}
    >
      <div className="relative h-full w-full">
        <canvas
          ref={canvas}
          aria-hidden
          className="pointer-events-none absolute inset-0 h-full w-full"
        />
        <div className="absolute inset-0 grid place-items-center">
          <div ref={slot} className="h-[80%] w-full" />
        </div>
      </div>
    </div>
  );
}

/* ───────────────────────────── AI Engine ───────────────────────────── */

interface ChatMessage {
  id: string;
  role: "user" | "assistant";
  content: string;
  phase?: ParticleAgentState;
}

interface SpeechRecognitionAlternativeLike {
  transcript: string;
}

interface SpeechRecognitionResultLike {
  isFinal: boolean;
  0: SpeechRecognitionAlternativeLike;
}

interface SpeechRecognitionEventLike {
  results: ArrayLike<SpeechRecognitionResultLike>;
}

interface SpeechRecognitionLike {
  continuous: boolean;
  interimResults: boolean;
  lang: string;
  onresult: ((event: SpeechRecognitionEventLike) => void) | null;
  onerror: ((event: { error?: string }) => void) | null;
  onend: (() => void) | null;
  start(): void;
  stop(): void;
}

const API_KEY_STORAGE = "dark_ai_gemini_key";

const STARTER_PROMPTS = [
  "Analyze 15% of 2,480",
  "Research how your particles work",
  "Review: Make this launch note punchier",
  "Write a 2-line sci-fi story",
];



function inferCognitiveState(prompt: string): ParticleAgentState {
  const lower = prompt.toLowerCase();
  if (
    /\b(calc|calculate|percent|%|sum|average|math|compare|analy[sz]e|budget|convert|roi|ratio|\d+\s*[\+\-\*\/\^]\s*\d+)\b/.test(
      lower,
    )
  ) {
    return "analyse";
  }
  if (
    /\b(review|proofread|rewrite|edit|critique|fix|polish|improve|check)\b/.test(
      lower,
    )
  ) {
    return "review";
  }
  if (
    prompt.length > 160 ||
    /\b(read|summari[sz]e|tldr|tl;dr|extract|key points)\b/.test(lower)
  ) {
    return "reading";
  }
  if (
    /\b(research|what is|how does|why does|explain|history|define|who is|tell me about)\b/.test(
      lower,
    )
  ) {
    return "research";
  }
  return "thinking";
}

function safeEvalArithmetic(expr: string): number | null {
  const cleaned = expr.replace(/,/g, "").replace(/\s+/g, "");
  if (!/^[0-9+\-*/().^]+$/.test(cleaned) || cleaned.length > 80) return null;
  const tokens = cleaned.match(/\d*\.?\d+|[+\-*/()^]/g);
  if (!tokens) return null;

  let pos = 0;
  const peek = () => tokens[pos];
  const consume = () => tokens[pos++];

  function parseExpression(): number {
    let val = parseTerm();
    while (peek() === "+" || peek() === "-") {
      const op = consume();
      const rhs = parseTerm();
      val = op === "+" ? val + rhs : val - rhs;
    }
    return val;
  }

  function parseTerm(): number {
    let val = parsePower();
    while (peek() === "*" || peek() === "/") {
      const op = consume();
      const rhs = parsePower();
      if (op === "/" && rhs === 0) return Number.NaN;
      val = op === "*" ? val * rhs : val / rhs;
    }
    return val;
  }

  function parsePower(): number {
    const base = parseUnary();
    if (peek() === "^") {
      consume();
      return Math.pow(base, parsePower());
    }
    return base;
  }

  function parseUnary(): number {
    if (peek() === "-") {
      consume();
      return -parseUnary();
    }
    if (peek() === "+") {
      consume();
      return parseUnary();
    }
    if (peek() === "(") {
      consume();
      const val = parseExpression();
      if (peek() === ")") consume();
      return val;
    }
    const raw = consume();
    return raw !== undefined ? Number(raw) : Number.NaN;
  }

  const result = parseExpression();
  if (pos !== tokens.length || !Number.isFinite(result)) return null;
  return result;
}

function generateLocalReply(
  prompt: string,
  history: ChatMessage[],
  userName: string | null,
): string {
  const trimmed = prompt.trim();
  const lower = trimmed.toLowerCase();

  // Name introduction
  const nameMatch = trimmed.match(/(?:my name is|i'm|i am|call me)\s+([a-zA-Z]{2,20})\b/i);
  if (nameMatch && trimmed.split(/\s+/).length <= 8) {
    const name = nameMatch[1].charAt(0).toUpperCase() + nameMatch[1].slice(1);
    return `Nice to meet you, ${name}. I'm ready whenever you want to brainstorm, analyze numbers, review drafts, or talk through an idea.`;
  }

  // Greetings
  if (/^(hi|hello|hey|yo|sup|good morning|good afternoon|good evening)[!.?\s]*$/i.test(trimmed)) {
    return userName
      ? `Hey ${userName}—I'm here and listening. What are we working on?`
      : "Hey—I'm here and listening. Ask me to calculate something, review a draft, explain a concept, or tap the mic to talk.";
  }

  // Percentage queries: "15% of 2480"
  const pctMatch = trimmed.match(/(\d+(?:\.\d+)?)\s*%\s*of\s*([\d,]+(?:\.\d+)?)/i);
  if (pctMatch) {
    const pct = Number(pctMatch[1]);
    const base = Number(pctMatch[2].replace(/,/g, ""));
    if (Number.isFinite(pct) && Number.isFinite(base)) {
      const value = (pct / 100) * base;
      const fmt = (n: number) =>
        n.toLocaleString(undefined, { maximumFractionDigits: 4 });
      return `${pct}% of ${fmt(base)} is ${fmt(value)}.\n\n• Remainder (${fmt(100 - pct)}%): ${fmt(base - value)}\n• Plus ${pct}%: ${fmt(base + value)}`;
    }
  }

  // General arithmetic expression inside prompt
  const mathCandidate = trimmed
    .replace(/^(what is|what's|calculate|calc|solve|compute|analyze)\s+/i, "")
    .replace(/\?+$/, "")
    .replace(/\bx\b/gi, "*")
    .trim();
  if (/[0-9]/.test(mathCandidate) && /[+\-*/^]/.test(mathCandidate)) {
    const val = safeEvalArithmetic(mathCandidate);
    if (val !== null) {
      return `${mathCandidate} = ${val.toLocaleString(undefined, { maximumFractionDigits: 6 })}.`;
    }
  }

  // Time & date
  if (/\b(what time|current time|time is it)\b/.test(lower)) {
    const now = new Date();
    return `It's ${now.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" })} on ${now.toLocaleDateString([], { weekday: "long", month: "long", day: "numeric" })}.`;
  }
  if (/\b(what day|what date|today's date)\b/.test(lower)) {
    const now = new Date();
    return `Today is ${now.toLocaleDateString([], { weekday: "long", year: "numeric", month: "long", day: "numeric" })}.`;
  }

  // Self / particle architecture explanation
  if (/\b(particle|webgl|shader|how do you work|how your particles|who are you|what can you do)\b/.test(lower)) {
    return "I'm a WebGL particle agent rendered from tens of thousands of spring-driven points—no 3D engine, just custom vertex and fragment shaders. My pose and light patterns shift automatically with what we're doing: leaning in while you type, sweeping text lines during reviews, spinning a grid for research, and opening a voice waveform when speaking.";
  }

  // Review / edit / summarize text
  if (/\b(review|rewrite|edit|polish|punchier|summari[sz]e|improve)\b/.test(lower)) {
    const colonIdx = trimmed.indexOf(":");
    const body = colonIdx !== -1 ? trimmed.slice(colonIdx + 1).trim() : trimmed;
    const words = body.split(/\s+/).filter(Boolean);
    const sentences = body.split(/[.!?]+/).filter((s) => s.trim().length > 0);
    if (words.length >= 12) {
      const readSec = Math.max(3, Math.round((words.length / 220) * 60));
      return `Quick review (${words.length} words, ${sentences.length} sentence${sentences.length === 1 ? "" : "s"}, ~${readSec}s read):\n\n• Lead with the sharpest outcome in the first 8 words.\n• Trim filler qualifiers so each sentence carries one clear idea.\n• End with a single concrete action or takeaway.\n\nIf you want a live full rewrite, paste a Gemini API key under the Key icon in the top bar.`;
    }
    return `Tighter take on "${body}": lead with the core benefit first, cut any setup phrase, and keep it to one crisp sentence. Share the full draft after a colon and I'll break down its pacing and clarity.`;
  }

  // Creative short story / poem
  if (/\b(story|poem|haiku|sci-fi|creative|joke)\b/.test(lower)) {
    if (/\bhaiku\b/.test(lower)) {
      return "Dust gathers in dark,\nQuiet light traces a thought—\nSignal wakes the room.";
    }
    if (/\bjoke\b/.test(lower)) {
      return "Why did the shader fail its job interview? Too many edge cases and zero depth test.";
    }
    return "At midnight the observatory's particle archive drifted out of alignment, spelling a single coordinate no telescope had mapped. When the technician whispered hello, the dust turned its head to listen.";
  }

  // Follow-up awareness
  if (/\b(more|elaborate|go on|why|continue)\b/.test(lower) && history.length > 0) {
    return "Going a layer deeper: break the problem into inputs, constraints, and the smallest testable step. If you connect a Gemini API key via the Key button above, I can run full live reasoning and deep follow-ups on any topic.";
  }

  // Thoughtful structured fallback
  const prefix = userName ? `${userName}, here's` : "Here's";
  return `${prefix} a focused angle on "${trimmed}":\n\n1. Clarify the exact goal or output you want.\n2. Isolate the main constraint (time, budget, or scope).\n3. Test the fastest working version first, then iterate.\n\nRunning in Local AI mode—add a Gemini API key in the top bar anytime for full live LLM responses.`;
}

async function fetchGeminiReply(
  apiKey: string,
  history: ChatMessage[],
  userText: string,
): Promise<string> {
  const contents = [
    ...history.slice(-10).map((m) => ({
      role: m.role === "assistant" ? "model" : "user",
      parts: [{ text: m.content }],
    })),
    { role: "user", parts: [{ text: userText }] },
  ];

  const response = await fetch(
    `https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=${encodeURIComponent(apiKey)}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        systemInstruction: {
          parts: [
            {
              text: "You are Dark AI, a concise, perceptive, calm AI assistant rendered as a luminous WebGL particle bust. Keep replies clear, helpful, and compact enough to read comfortably on a phone screen (usually 1-3 short paragraphs or tight bullets).",
            },
          ],
        },
        contents,
      }),
    },
  );

  if (!response.ok) {
    const errData = await response.json().catch(() => ({}));
    const msg =
      (errData as { error?: { message?: string } })?.error?.message ||
      `API request failed (${response.status})`;
    throw new Error(msg);
  }

  const data = (await response.json()) as {
    candidates?: Array<{
      content?: { parts?: Array<{ text?: string }> };
    }>;
  };
  const text = data.candidates?.[0]?.content?.parts
    ?.map((p) => p.text ?? "")
    .join("")
    .trim();

  if (!text) throw new Error("Empty response from Gemini API.");
  return text;
}

/* ───────────────────────────── Lip Sync & Audio Craft ───────────────────────────── */

function charToViseme(ch: string): MouthShape {
  const c = ch.toLowerCase();
  if ("aáàâä".includes(c)) return { open: 0.95, wide: 1.05 };
  if ("eéèêiíìîy".includes(c)) return { open: 0.62, wide: 1.38 };
  if ("oóòôöuúùûw".includes(c)) return { open: 0.78, wide: 0.62 };
  if ("mbp".includes(c)) return { open: 0.03, wide: 0.84 };
  if ("fv".includes(c)) return { open: 0.18, wide: 1.08 };
  if ("sztdnlrcgkjqhx".includes(c)) return { open: 0.3, wide: 1.05 };
  return { open: 0.08, wide: 0.95 };
}

function pickPreferredVoice(): SpeechSynthesisVoice | null {
  try {
    const voices = window.speechSynthesis?.getVoices?.() ?? [];
    if (!voices.length) return null;
    const en = voices.filter((v) => v.lang.toLowerCase().startsWith("en"));
    const localEn = en.filter((v) => v.localService);
    const pool = localEn.length ? localEn : en.length ? en : voices;
    return (
      pool.find((v) => /natural|neural|samantha|google us|aria|jenny|zira|default/i.test(v.name)) ??
      pool.find((v) => v.default) ??
      pool[0]
    );
  } catch {
    return null;
  }
}

/** Subtle hardware-grade harmonic UI chime via Web Audio API. */
function playChime(kind: "start" | "end" | "tap") {
  try {
    const AudioCtx =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
    if (!AudioCtx) return;
    const ctx = new AudioCtx();
    const now = ctx.currentTime;
    const freqs =
      kind === "start" ? [440, 587.33] : kind === "end" ? [523.25, 392] : [660];
    freqs.forEach((f, i) => {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = "sine";
      osc.frequency.setValueAtTime(f, now + i * 0.075);
      gain.gain.setValueAtTime(0.0001, now + i * 0.075);
      gain.gain.exponentialRampToValueAtTime(0.045, now + i * 0.075 + 0.02);
      gain.gain.exponentialRampToValueAtTime(0.0001, now + i * 0.075 + 0.22);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(now + i * 0.075);
      osc.stop(now + i * 0.075 + 0.24);
    });
    window.setTimeout(() => ctx.close().catch(() => {}), 500);
  } catch {
    // ignore audio context restrictions
  }
}

function formatTimer(seconds: number): string {
  const m = Math.floor(seconds / 60);
  const s = seconds % 60;
  return `${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
}

const AURA_BY_STATE: Record<ParticleAgentState, string> = {
  idle: "radial-gradient(65% 50% at 50% 48%, rgba(66,133,244,0.13) 0%, rgba(139,92,246,0.05) 48%, rgba(0,0,0,0) 100%)",
  listening:
    "radial-gradient(70% 55% at 50% 54%, rgba(56,189,248,0.20) 0%, rgba(66,133,244,0.08) 46%, rgba(0,0,0,0) 100%)",
  voice:
    "radial-gradient(72% 58% at 50% 52%, rgba(56,189,248,0.24) 0%, rgba(99,102,241,0.10) 48%, rgba(0,0,0,0) 100%)",
  thinking:
    "radial-gradient(70% 54% at 50% 45%, rgba(129,140,248,0.24) 0%, rgba(168,85,247,0.09) 48%, rgba(0,0,0,0) 100%)",
  research:
    "radial-gradient(70% 54% at 50% 46%, rgba(96,165,250,0.22) 0%, rgba(129,140,248,0.09) 48%, rgba(0,0,0,0) 100%)",
  review:
    "radial-gradient(68% 52% at 50% 46%, rgba(147,197,253,0.20) 0%, rgba(99,102,241,0.08) 50%, rgba(0,0,0,0) 100%)",
  analyse:
    "radial-gradient(70% 55% at 50% 50%, rgba(45,212,191,0.20) 0%, rgba(59,130,246,0.08) 50%, rgba(0,0,0,0) 100%)",
  reading:
    "radial-gradient(68% 52% at 50% 46%, rgba(125,211,252,0.19) 0%, rgba(99,102,241,0.07) 50%, rgba(0,0,0,0) 100%)",
  speaking:
    "radial-gradient(74% 60% at 50% 52%, rgba(96,165,250,0.26) 0%, rgba(192,132,252,0.12) 48%, rgba(0,0,0,0) 100%)",
  streaming:
    "radial-gradient(72% 55% at 50% 48%, rgba(129,140,248,0.24) 0%, rgba(56,189,248,0.10) 48%, rgba(0,0,0,0) 100%)",
  error:
    "radial-gradient(68% 52% at 50% 50%, rgba(248,113,113,0.24) 0%, rgba(185,28,28,0.08) 48%, rgba(0,0,0,0) 100%)",
  asleep:
    "radial-gradient(60% 45% at 50% 50%, rgba(148,163,184,0.06) 0%, rgba(0,0,0,0) 100%)",
};

function SparkEmblem({ active }: { active: boolean }) {
  return (
    <svg
      width="18"
      height="18"
      viewBox="0 0 24 24"
      fill="none"
      aria-hidden="true"
      className={`shrink-0 transition-transform duration-700 ${active ? "scale-110" : ""}`}
    >
      <defs>
        <linearGradient id="sparkGrad" x1="2" y1="2" x2="22" y2="22" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#93C5FD" />
          <stop offset="55%" stopColor="#C4B5FD" />
          <stop offset="100%" stopColor="#FFFFFF" />
        </linearGradient>
      </defs>
      <path
        d="M12 2C12.7 7.6 16.4 11.3 22 12C16.4 12.7 12.7 16.4 12 22C11.3 16.4 7.6 12.7 2 12C7.6 11.3 11.3 7.6 12 2Z"
        fill="url(#sparkGrad)"
      />
    </svg>
  );
}

/** Real-time 24-band microphone FFT spectrum visualizer (only renders with a live AnalyserNode). */
function RealMicWaveform({
  analyser,
}: {
  analyser: AnalyserNode | null;
}) {
  const [bars, setBars] = useState<number[]>(() => Array(24).fill(0));

  useEffect(() => {
    if (!analyser) return;
    let raf = 0;
    const bins = new Uint8Array(analyser.frequencyBinCount);
    const step = Math.max(1, Math.floor(bins.length / 24));
    const tick = () => {
      analyser.getByteFrequencyData(bins);
      const next: number[] = [];
      for (let i = 0; i < 24; i++) {
        const val = (bins[Math.min(bins.length - 1, i * step)] ?? 0) / 255;
        next.push(val);
      }
      setBars(next);
      raf = requestAnimationFrame(tick);
    };
    raf = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(raf);
  }, [analyser]);

  if (!analyser) return null;

  return (
    <div
      aria-label="Live microphone input level"
      className="flex h-7 items-center justify-center gap-[3px]"
    >
      {bars.map((v, i) => (
        <span
          key={i}
          style={{ height: `${Math.max(3, Math.round(v * 26))}px` }}
          className="w-[2.5px] rounded-full bg-gradient-to-t from-sky-500/70 to-sky-200"
        />
      ))}
    </div>
  );
}

/* ───────────────────────────── Flagship AI App ───────────────────────────── */

export default function App() {
  const [state, setState] = useState<ParticleAgentState>("idle");
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [input, setInput] = useState("");
  const [isBusy, setIsBusy] = useState(false);
  const [liveMode, setLiveMode] = useState(false);
  const [liveSeconds, setLiveSeconds] = useState(0);
  const [isSpeaking, setIsSpeaking] = useState(false);
  const [liveSpeaker, setLiveSpeaker] = useState<"user" | "agent">("agent");
  const [liveCaption, setLiveCaption] = useState<string>("");
  const [showKeyboard, setShowKeyboard] = useState(false);
  const [showStates, setShowStates] = useState(false);
  const [chatExpanded, setChatExpanded] = useState(false);
  const [ttsEnabled, setTtsEnabled] = useState(true);
  const [speechRate, setSpeechRate] = useState<number>(1.04);
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [isListeningMic, setIsListeningMic] = useState(false);
  const [micLevel, setMicLevel] = useState<number>(0);
  const [micAnalyser, setMicAnalyser] = useState<AnalyserNode | null>(null);
  const [statusNotice, setStatusNotice] = useState<string | null>(null);
  const [showApiModal, setShowApiModal] = useState(false);
  const [apiKey, setApiKey] = useState<string>(() => {
    try {
      return window.localStorage.getItem(API_KEY_STORAGE) ?? "";
    } catch {
      return "";
    }
  });
  const [apiKeyDraft, setApiKeyDraft] = useState(apiKey);

  const engineRef = useRef<FigureEngine | null>(null);
  const mouthRef = useRef<MouthShape | null>(null);
  const messagesEndRef = useRef<HTMLDivElement>(null);
  const recognitionRef = useRef<SpeechRecognitionLike | null>(null);
  const audioCtxRef = useRef<AudioContext | null>(null);
  const micStreamRef = useRef<MediaStream | null>(null);
  const micRafRef = useRef<number>(0);
  const streamTimerRef = useRef<number>(0);
  const mouthRafRef = useRef<number>(0);
  const sleepTimerRef = useRef<number>(0);
  const liveRestartTimerRef = useRef<number>(0);
  const ttsStartWatchdogRef = useRef<number>(0);
  const activeUtteranceRef = useRef<SpeechSynthesisUtterance | null>(null);
  const speechUnlockedRef = useRef(false);
  const lastSpokenTextRef = useRef<string>("");
  const userNameRef = useRef<string | null>(null);
  const liveModeRef = useRef(false);
  const isBusyRef = useRef(false);
  const isSpeakingRef = useRef(false);
  const messagesRef = useRef<ChatMessage[]>([]);
  const startListeningRef = useRef<() => Promise<void>>(async () => {});

  useEffect(() => {
    liveModeRef.current = liveMode;
  }, [liveMode]);

  useEffect(() => {
    isBusyRef.current = isBusy;
  }, [isBusy]);

  useEffect(() => {
    isSpeakingRef.current = isSpeaking;
  }, [isSpeaking]);

  useEffect(() => {
    messagesRef.current = messages;
  }, [messages]);

  useEffect(() => {
    if (!liveMode) {
      setLiveSeconds(0);
      return;
    }
    const id = window.setInterval(() => setLiveSeconds((s) => s + 1), 1000);
    return () => window.clearInterval(id);
  }, [liveMode]);

  const handleEngineReady = useCallback((eng: FigureEngine | null) => {
    engineRef.current = eng;
  }, []);

  const resetSleepTimer = useCallback(() => {
    window.clearTimeout(sleepTimerRef.current);
    if (liveModeRef.current) return;
    sleepTimerRef.current = window.setTimeout(() => {
      setState((prev) => (prev === "idle" ? "asleep" : prev));
    }, 45000);
  }, []);

  const unlockSpeechAudio = useCallback(() => {
    if (typeof window === "undefined" || !("speechSynthesis" in window)) return;
    try {
      window.speechSynthesis.getVoices?.();
      window.speechSynthesis.resume?.();
      if (!speechUnlockedRef.current) {
        speechUnlockedRef.current = true;
        const primer = new SpeechSynthesisUtterance(" ");
        primer.volume = 0;
        primer.rate = 10;
        window.speechSynthesis.speak(primer);
      }
    } catch {
      // ignore
    }
  }, []);

  const stopSpeaking = useCallback(() => {
    window.clearTimeout(ttsStartWatchdogRef.current);
    cancelAnimationFrame(mouthRafRef.current);
    mouthRafRef.current = 0;
    mouthRef.current = null;
    activeUtteranceRef.current = null;
    isSpeakingRef.current = false;
    setIsSpeaking(false);
    try {
      if (window.speechSynthesis?.speaking || window.speechSynthesis?.pending) {
        window.speechSynthesis.cancel();
      }
    } catch {
      // ignore
    }
  }, []);

  const stopMic = useCallback((preserveVoiceState = false) => {
    window.clearTimeout(liveRestartTimerRef.current);
    cancelAnimationFrame(micRafRef.current);
    micRafRef.current = 0;
    try {
      if (recognitionRef.current) {
        recognitionRef.current.onend = null;
        recognitionRef.current.onerror = null;
        recognitionRef.current.onresult = null;
        recognitionRef.current.stop();
      }
    } catch {
      // ignore
    }
    recognitionRef.current = null;
    if (micStreamRef.current) {
      micStreamRef.current.getTracks().forEach((t) => t.stop());
      micStreamRef.current = null;
    }
    if (audioCtxRef.current) {
      audioCtxRef.current.close().catch(() => {});
      audioCtxRef.current = null;
    }
    setMicAnalyser(null);
    setIsListeningMic(false);
    setMicLevel(0);
    if (!preserveVoiceState) {
      setState((prev) => (prev === "voice" ? "idle" : prev));
    }
  }, []);

  useEffect(() => {
    const onVoices = () => {
      try {
        window.speechSynthesis?.getVoices?.();
      } catch {
        // ignore
      }
    };
    try {
      window.speechSynthesis?.getVoices?.();
      window.speechSynthesis?.addEventListener?.("voiceschanged", onVoices);
    } catch {
      // ignore
    }
    resetSleepTimer();
    return () => {
      try {
        window.speechSynthesis?.removeEventListener?.("voiceschanged", onVoices);
      } catch {
        // ignore
      }
      liveModeRef.current = false;
      window.clearTimeout(sleepTimerRef.current);
      window.clearTimeout(liveRestartTimerRef.current);
      window.clearInterval(streamTimerRef.current);
      stopMic(true);
      stopSpeaking();
    };
  }, [resetSleepTimer, stopMic, stopSpeaking]);

  useEffect(() => {
    messagesEndRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [messages, chatExpanded]);

  /** Speaks ONLY via real browser speechSynthesis. Never fakes mouth movement if audio doesn't start. */
  const speakText = useCallback(
    (text: string, onDone?: () => void) => {
      const clean = text.replace(/[*_`#•]/g, " ").replace(/\s+/g, " ").trim();
      lastSpokenTextRef.current = clean;
      const shouldSpeak = (ttsEnabled || liveModeRef.current) && clean.length > 0;

      if (!shouldSpeak) {
        setState("idle");
        onDone?.();
        resetSleepTimer();
        return;
      }

      if (typeof window === "undefined" || !("speechSynthesis" in window)) {
        setStatusNotice("Speech output is not supported in this browser view. Build the Android APK or open in Chrome for real voice.");
        setState("idle");
        onDone?.();
        resetSleepTimer();
        return;
      }

      stopSpeaking();
      const synth = window.speechSynthesis;
      const utterance = new SpeechSynthesisUtterance(clean);
      activeUtteranceRef.current = utterance;
      const voice = pickPreferredVoice();
      if (voice) utterance.voice = voice;
      utterance.lang = voice?.lang || "en-US";
      utterance.volume = 1;
      utterance.rate = speechRate;
      utterance.pitch = 1.0;

      let charCursor = 0;
      let currentOpen = 0.08;
      let currentWide = 0.95;
      let lastFrame = performance.now();
      let boundaryDriven = false;
      let startedAt = performance.now();
      let ttsActuallyStarted = false;
      let finished = false;

      const runMouthLoop = (now: number) => {
        const dt = Math.min(0.05, (now - lastFrame) / 1000);
        lastFrame = now;
        const elapsed = (now - startedAt) / 1000;
        const estIdx = boundaryDriven
          ? charCursor
          : Math.floor(elapsed * 14.5 * speechRate) % Math.max(1, clean.length);
        const ch = clean[Math.min(clean.length - 1, estIdx)] ?? " ";
        const target = charToViseme(ch);
        const cadence = 0.72 + 0.28 * Math.abs(Math.sin(elapsed * 11.2));
        const goalOpen = target.open * cadence;
        const ease = Math.min(1, dt * 18);
        currentOpen += (goalOpen - currentOpen) * ease;
        currentWide += (target.wide - currentWide) * ease;
        mouthRef.current = { open: currentOpen, wide: currentWide };
        mouthRafRef.current = requestAnimationFrame(runMouthLoop);
      };

      const finish = () => {
        if (finished) return;
        finished = true;
        window.clearTimeout(ttsStartWatchdogRef.current);
        cancelAnimationFrame(mouthRafRef.current);
        mouthRafRef.current = 0;
        mouthRef.current = null;
        activeUtteranceRef.current = null;
        isSpeakingRef.current = false;
        setIsSpeaking(false);
        if (liveModeRef.current) {
          onDone?.();
        } else {
          setState("idle");
          resetSleepTimer();
        }
      };

      // ONLY enter speaking state when real audio playback actually begins!
      utterance.onstart = () => {
        ttsActuallyStarted = true;
        window.clearTimeout(ttsStartWatchdogRef.current);
        startedAt = performance.now();
        lastFrame = startedAt;
        isSpeakingRef.current = true;
        setIsSpeaking(true);
        setState("speaking");
        setLiveSpeaker("agent");
        setLiveCaption(clean);
        cancelAnimationFrame(mouthRafRef.current);
        mouthRafRef.current = requestAnimationFrame(runMouthLoop);
      };

      utterance.onboundary = (event) => {
        if (typeof event.charIndex === "number") {
          boundaryDriven = true;
          charCursor = event.charIndex;
        }
      };

      utterance.onend = finish;
      utterance.onerror = () => {
        setStatusNotice("Speech audio was blocked by this browser view. Open in Chrome or build the Android APK for real voice.");
        finish();
      };

      const launch = () => {
        try {
          synth.speak(utterance);
          synth.resume?.();
        } catch {
          setStatusNotice("Could not start speech audio in this browser view.");
          finish();
          return;
        }
        // If real TTS never starts within 1.1s, do NOT fake speaking — notify honestly and stay idle.
        ttsStartWatchdogRef.current = window.setTimeout(() => {
          if (!ttsActuallyStarted) {
            try {
              synth.cancel();
            } catch {
              // ignore
            }
            setStatusNotice("Device speech audio is blocked in this preview. Build the Android APK or open in Chrome to hear real voice.");
            finish();
          }
        }, 1100);
      };

      if (synth.speaking || synth.pending) {
        synth.cancel();
        window.setTimeout(launch, 60);
      } else {
        launch();
      }
    },
    [ttsEnabled, speechRate, resetSleepTimer, stopSpeaking],
  );

  const sendMessage = useCallback(
    async (rawText?: string) => {
      const text = (rawText ?? input).trim();
      if (!text || isBusyRef.current) return;

      unlockSpeechAudio();
      stopMic(true);
      stopSpeaking();
      window.clearTimeout(sleepTimerRef.current);
      window.clearInterval(streamTimerRef.current);
      setStatusNotice(null);
      setInput("");
      setIsBusy(true);
      isBusyRef.current = true;
      setLiveSpeaker("user");
      setLiveCaption(text);

      const nameMatch = text.match(/(?:my name is|i'm|i am|call me)\s+([a-zA-Z]{2,20})\b/i);
      if (nameMatch) {
        userNameRef.current =
          nameMatch[1].charAt(0).toUpperCase() + nameMatch[1].slice(1);
      }

      const priorHistory = messagesRef.current;
      const userMsg: ChatMessage = {
        id: `u-${Date.now()}`,
        role: "user",
        content: text,
      };
      setMessages([...priorHistory, userMsg]);

      const cognitivePhase = inferCognitiveState(text);
      setState(cognitivePhase);
      engineRef.current?.ripple(1.1);

      let fullReply = "";
      let failed = false;

      try {
        if (apiKey.trim()) {
          fullReply = await fetchGeminiReply(apiKey.trim(), priorHistory, text);
        } else {
          await new Promise((r) => window.setTimeout(r, 420));
          fullReply = generateLocalReply(text, priorHistory, userNameRef.current);
        }
      } catch (err) {
        failed = true;
        const msg = err instanceof Error ? err.message : "Could not reach Gemini API.";
        fullReply = `Connection error: ${msg}. Check your API key or clear it to use Offline Basic mode.`;
      }

      if (failed) {
        setState("error");
        engineRef.current?.pulse();
        setLiveSpeaker("agent");
        setLiveCaption(fullReply);
        setMessages((prev) => [
          ...prev,
          {
            id: `a-${Date.now()}`,
            role: "assistant",
            content: fullReply,
            phase: "error",
          },
        ]);
        setIsBusy(false);
        isBusyRef.current = false;
        window.setTimeout(() => {
          if (liveModeRef.current) {
            void startListeningRef.current();
          } else {
            setState("idle");
            resetSleepTimer();
          }
        }, 2000);
        return;
      }

      const assistantId = `a-${Date.now()}`;
      setMessages((prev) => [
        ...prev,
        {
          id: assistantId,
          role: "assistant",
          content: liveModeRef.current ? fullReply : "",
          phase: cognitivePhase,
        },
      ]);

      if (liveModeRef.current) {
        setIsBusy(false);
        isBusyRef.current = false;
        setLiveSpeaker("agent");
        setLiveCaption(fullReply);
        engineRef.current?.ripple(1.3);
        speakText(fullReply, () => {
          if (liveModeRef.current && !isBusyRef.current) {
            liveRestartTimerRef.current = window.setTimeout(() => {
              if (liveModeRef.current && !isBusyRef.current && !isSpeakingRef.current) {
                void startListeningRef.current();
              }
            }, 320);
          }
        });
        return;
      }

      setState("streaming");
      setLiveSpeaker("agent");
      const words = fullReply.split(/(\s+)/);
      let cursor = 0;
      streamTimerRef.current = window.setInterval(() => {
        cursor = Math.min(words.length, cursor + 3);
        const partial = words.slice(0, cursor).join("");
        setMessages((prev) =>
          prev.map((m) => (m.id === assistantId ? { ...m, content: partial } : m)),
        );
        setLiveCaption(partial);
        if (cursor >= words.length) {
          window.clearInterval(streamTimerRef.current);
          setIsBusy(false);
          isBusyRef.current = false;
          engineRef.current?.ripple(1.4);
          speakText(fullReply);
        }
      }, 24);
    },
    [apiKey, input, resetSleepTimer, speakText, stopMic, stopSpeaking, unlockSpeechAudio],
  );

  /** Real microphone + SpeechRecognition ONLY. Fails cleanly without faking voice activity. */
  const startListening = useCallback(async () => {
    stopMic(true);
    setStatusNotice(null);
    window.clearTimeout(sleepTimerRef.current);

    const SpeechRecCtor =
      (window as unknown as { SpeechRecognition?: new () => SpeechRecognitionLike }).SpeechRecognition ||
      (window as unknown as { webkitSpeechRecognition?: new () => SpeechRecognitionLike }).webkitSpeechRecognition;

    if (!SpeechRecCtor || !navigator.mediaDevices?.getUserMedia) {
      liveModeRef.current = false;
      setLiveMode(false);
      stopMic();
      setState("idle");
      setShowKeyboard(true);
      setStatusNotice("Real microphone input isn't supported in this browser view. Build the Android APK or open in Chrome.");
      return;
    }

    // Require real microphone stream first — never fake voice state without a real mic
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      micStreamRef.current = stream;
      const AudioCtx =
        window.AudioContext ||
        (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      const ctx = new AudioCtx();
      audioCtxRef.current = ctx;
      const source = ctx.createMediaStreamSource(stream);
      const analyser = ctx.createAnalyser();
      analyser.fftSize = 256;
      source.connect(analyser);
      setMicAnalyser(analyser);

      const bins = new Uint8Array(analyser.frequencyBinCount);
      const measureLevel = () => {
        analyser.getByteTimeDomainData(bins);
        let sum = 0;
        for (let i = 0; i < bins.length; i++) {
          const v = (bins[i] - 128) / 128;
          sum += v * v;
        }
        const rms = Math.sqrt(sum / bins.length);
        setMicLevel(Math.min(1, rms * 4.8));
        micRafRef.current = requestAnimationFrame(measureLevel);
      };
      micRafRef.current = requestAnimationFrame(measureLevel);
    } catch {
      liveModeRef.current = false;
      setLiveMode(false);
      stopMic();
      setState("idle");
      setShowKeyboard(true);
      setStatusNotice("Microphone access was blocked here. Allow mic access in Chrome or build the Android APK.");
      return;
    }

    try {
      const rec = new SpeechRecCtor();
      rec.continuous = false;
      rec.interimResults = true;
      rec.lang = "en-US";
      let latestTranscript = "";
      let dispatched = false;

      rec.onresult = (event) => {
        let combined = "";
        let hasFinal = false;
        for (let i = 0; i < event.results.length; i++) {
          combined += event.results[i][0].transcript;
          if (event.results[i].isFinal) hasFinal = true;
        }
        latestTranscript = combined.trim();
        if (latestTranscript) {
          setLiveSpeaker("user");
          setLiveCaption(latestTranscript);
          if (!liveModeRef.current) setInput(latestTranscript);
        }
        if (hasFinal && latestTranscript && !dispatched) {
          dispatched = true;
          stopMic(true);
          void sendMessage(latestTranscript);
        }
      };

      rec.onerror = (event) => {
        const err = event?.error ?? "";
        if (err === "not-allowed" || err === "service-not-allowed" || err === "audio-capture") {
          liveModeRef.current = false;
          setLiveMode(false);
          stopMic();
          setState("idle");
          setShowKeyboard(true);
          setStatusNotice("Microphone permission was denied. Allow mic access in Chrome or build the Android APK.");
          return;
        }
        if (liveModeRef.current && (err === "no-speech" || err === "aborted")) {
          stopMic(true);
          liveRestartTimerRef.current = window.setTimeout(() => {
            if (liveModeRef.current && !isBusyRef.current && !isSpeakingRef.current) {
              void startListeningRef.current();
            }
          }, 350);
          return;
        }
        stopMic();
      };

      rec.onend = () => {
        if (dispatched) return;
        if (latestTranscript && !isBusyRef.current) {
          dispatched = true;
          stopMic(true);
          void sendMessage(latestTranscript);
          return;
        }
        if (liveModeRef.current && !isBusyRef.current && !isSpeakingRef.current) {
          stopMic(true);
          liveRestartTimerRef.current = window.setTimeout(() => {
            if (liveModeRef.current && !isBusyRef.current && !isSpeakingRef.current) {
              void startListeningRef.current();
            }
          }, 350);
        } else {
          stopMic();
        }
      };

      recognitionRef.current = rec;
      rec.start();
      setIsListeningMic(true);
      setState("voice");
      setLiveSpeaker("agent");
      setLiveCaption("Listening…");
    } catch {
      liveModeRef.current = false;
      setLiveMode(false);
      stopMic();
      setState("idle");
      setShowKeyboard(true);
      setStatusNotice("Could not start speech recognition in this browser.");
    }
  }, [sendMessage, stopMic]);

  useEffect(() => {
    startListeningRef.current = startListening;
  }, [startListening]);

  const toggleLiveMode = async () => {
    if (liveMode) {
      if (ttsEnabled) playChime("end");
      liveModeRef.current = false;
      setLiveMode(false);
      stopMic();
      stopSpeaking();
      setLiveCaption("");
      setState("idle");
      resetSleepTimer();
      return;
    }

    unlockSpeechAudio();
    playChime("start");
    liveModeRef.current = true;
    setLiveMode(true);
    setTtsEnabled(true);
    setShowKeyboard(false);
    setShowStates(false);
    setChatExpanded(false);
    setStatusNotice(null);
    engineRef.current?.ripple(1.25);
    await startListening();
  };

  const interruptAndListen = () => {
    if (!isSpeaking) return;
    if (ttsEnabled) playChime("tap");
    stopSpeaking();
    engineRef.current?.ripple(0.9);
    if (liveModeRef.current) {
      void startListening();
    } else {
      setState("idle");
    }
  };

  const toggleMic = async () => {
    if (isListeningMic) {
      stopMic();
      return;
    }
    unlockSpeechAudio();
    await startListening();
  };

  const selectState = (
    next: ParticleAgentState,
    buttonEl?: HTMLButtonElement | null,
  ) => {
    window.clearTimeout(sleepTimerRef.current);
    setState(next);
    engineRef.current?.ripple(0.6);
    buttonEl?.scrollIntoView({
      behavior: "smooth",
      inline: "center",
      block: "nearest",
    });
  };

  const copyMessage = (id: string, text: string) => {
    const done = () => {
      setCopiedId(id);
      window.setTimeout(() => setCopiedId((cur) => (cur === id ? null : cur)), 1500);
    };
    if (navigator.clipboard?.writeText) {
      navigator.clipboard.writeText(text).then(done).catch(() => {
        try {
          const ta = document.createElement("textarea");
          ta.value = text;
          document.body.appendChild(ta);
          ta.select();
          document.execCommand("copy");
          document.body.removeChild(ta);
          done();
        } catch {
          // ignore
        }
      });
    }
  };

  const saveApiKey = () => {
    const cleaned = apiKeyDraft.trim();
    setApiKey(cleaned);
    try {
      if (cleaned) window.localStorage.setItem(API_KEY_STORAGE, cleaned);
      else window.localStorage.removeItem(API_KEY_STORAGE);
    } catch {
      // ignore
    }
    setShowApiModal(false);
    setStatusNotice(cleaned ? "Connected to Gemini 2.5 Flash." : "Switched to Offline Basic mode.");
  };

  const currentMeta =
    PARTICLE_AGENT_STATES.find((item) => item.id === state) ??
    PARTICLE_AGENT_STATES[0];

  return (
    <div className="relative flex h-[100dvh] min-h-[540px] w-full flex-col overflow-hidden bg-[#030407] font-sans text-white antialiased selection:bg-sky-400/25">
      {/* Reactive Atmospheric Aura */}
      <div
        aria-hidden="true"
        style={{ background: AURA_BY_STATE[state] }}
        className="pointer-events-none absolute inset-0 transition-all duration-1000 ease-out"
      />
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-x-0 bottom-0 h-44 bg-gradient-to-t from-[#030407] via-[#030407]/70 to-transparent"
      />

      {/* Minimal Flagship Top Bar */}
      <header className="relative z-20 flex shrink-0 items-center justify-between gap-2 px-4 pt-[max(0.85rem,env(safe-area-inset-top))] pb-2 sm:px-6">
        <div className="flex min-w-0 items-center gap-2.5">
          <SparkEmblem active={liveMode || isBusy || isSpeaking} />
          <div className="flex min-w-0 items-center gap-2">
            <span className="truncate text-[13px] font-medium tracking-[-0.01em] text-white/95">
              Dark AI
            </span>
            <span className="inline-flex items-center gap-1.5 rounded-full border border-white/10 bg-white/[0.04] px-2.5 py-0.5 text-[11px] font-medium text-white/70 backdrop-blur-md">
              <span
                className={`h-1.5 w-1.5 rounded-full ${
                  state === "error"
                    ? "bg-red-400"
                    : liveMode
                      ? "animate-pulse bg-sky-400"
                      : state === "asleep"
                        ? "bg-white/25"
                        : isBusy || isSpeaking
                          ? "animate-pulse bg-indigo-300"
                          : "bg-white/60"
                }`}
              />
              <span>
                {liveMode
                  ? `${formatTimer(liveSeconds)} · ${currentMeta.label}`
                  : currentMeta.label}
              </span>
            </span>
          </div>
        </div>

        <div className="flex shrink-0 items-center gap-1.5">
          <button
            type="button"
            onClick={() => {
              setChatExpanded((v) => !v);
              setShowStates(false);
            }}
            aria-label="Toggle transcript"
            title="Transcript"
            className={`relative flex h-9 w-9 items-center justify-center rounded-full border backdrop-blur-md transition active:scale-95 ${
              chatExpanded
                ? "border-white/25 bg-white/15 text-white"
                : "border-white/10 bg-white/[0.04] text-white/65 hover:border-white/20 hover:text-white"
            }`}
          >
            <MessageSquareText className="h-4 w-4" />
            {messages.length > 0 && !chatExpanded && (
              <span className="absolute -top-0.5 -right-0.5 flex h-4 min-w-[16px] items-center justify-center rounded-full bg-sky-400 px-1 text-[9px] font-semibold text-black">
                {messages.length}
              </span>
            )}
          </button>

          <button
            type="button"
            onClick={() => {
              setShowStates((v) => !v);
              setChatExpanded(false);
            }}
            aria-expanded={showStates}
            aria-label="Visual states"
            title="Visual States"
            className={`flex h-9 w-9 items-center justify-center rounded-full border backdrop-blur-md transition active:scale-95 ${
              showStates
                ? "border-white/25 bg-white/15 text-white"
                : "border-white/10 bg-white/[0.04] text-white/65 hover:border-white/20 hover:text-white"
            }`}
          >
            <SlidersHorizontal className="h-4 w-4" />
          </button>

          <button
            type="button"
            onClick={() => {
              setApiKeyDraft(apiKey);
              setShowApiModal(true);
            }}
            aria-label="Engine and API settings"
            title={apiKey ? "Gemini 2.5 Flash Active" : "Add Gemini API Key"}
            className={`flex h-9 items-center gap-1.5 rounded-full border px-3 text-xs font-medium backdrop-blur-md transition active:scale-95 ${
              apiKey
                ? "border-sky-400/35 bg-sky-400/12 text-sky-200"
                : "border-white/10 bg-white/[0.04] text-white/70 hover:border-white/20 hover:text-white"
            }`}
          >
            <KeyRound className="h-3.5 w-3.5" />
            <span className="hidden sm:inline">{apiKey ? "Gemini Live" : "API Key"}</span>
          </button>
        </div>
      </header>

      {/* Main Particle Stage */}
      <main
        className="relative min-h-0 flex-1 w-full"
        onClick={() => {
          if (isSpeaking && liveMode) interruptAndListen();
        }}
      >
        <ParticleAgent
          state={state}
          level={micLevel}
          mouthRef={mouthRef}
          onEngineReady={handleEngineReady}
          className="h-full w-full bg-transparent"
        />

        {/* Real Mic Waveform & Editorial Live Caption */}
        {!chatExpanded && (liveCaption || micAnalyser || isSpeaking) && (
          <div className="pointer-events-none absolute inset-x-0 bottom-3 z-10 flex flex-col items-center gap-2.5 px-5">
            <RealMicWaveform analyser={micAnalyser} />

            {liveCaption && (
              <div className="flex max-w-md flex-col items-center gap-1 text-center">
                <span className="text-[10px] font-semibold tracking-[0.16em] text-white/40 uppercase">
                  {liveSpeaker === "user" ? "You" : "Dark AI"}
                </span>
                <p className="line-clamp-3 text-[15px] leading-snug font-normal tracking-[-0.01em] text-white/90 drop-shadow-[0_2px_12px_rgba(0,0,0,0.9)]">
                  {liveCaption}
                </p>
              </div>
            )}

            {isSpeaking ? (
              <button
                type="button"
                onClick={(e) => {
                  e.stopPropagation();
                  interruptAndListen();
                }}
                className="pointer-events-auto inline-flex items-center gap-1.5 rounded-full border border-white/15 bg-zinc-950/75 px-3.5 py-1.5 text-xs font-medium text-white/85 backdrop-blur-xl transition hover:border-white/30 hover:bg-white/15 active:scale-95"
              >
                <Hand className="h-3.5 w-3.5 text-sky-300" />
                <span>Interrupt</span>
              </button>
            ) : (
              liveSpeaker === "agent" &&
              lastSpokenTextRef.current && (
                <button
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    unlockSpeechAudio();
                    speakText(lastSpokenTextRef.current);
                  }}
                  className="pointer-events-auto inline-flex items-center gap-1.5 rounded-full border border-white/12 bg-zinc-950/70 px-3 py-1 text-[11px] font-medium text-white/75 backdrop-blur-xl transition hover:border-white/25 hover:text-white active:scale-95"
                >
                  <Volume2 className="h-3 w-3 text-sky-300" />
                  <span>Speak aloud</span>
                </button>
              )
            )}
          </div>
        )}

        {/* Slide-Up Transcript Sheet */}
        {chatExpanded && (
          <div
            className="absolute inset-x-0 bottom-2 z-20 flex justify-center px-3 sm:px-5"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex max-h-[44dvh] w-full max-w-xl flex-col overflow-hidden rounded-3xl border border-white/12 bg-zinc-950/85 shadow-[0_16px_60px_rgba(0,0,0,0.85)] backdrop-blur-2xl">
              <div className="flex items-center justify-between border-b border-white/[0.08] px-4 py-2.5">
                <span className="text-xs font-medium tracking-wide text-white/80">
                  Transcript
                </span>
                <div className="flex items-center gap-1">
                  {messages.length > 0 && (
                    <button
                      type="button"
                      onClick={() => {
                        setMessages([]);
                        setLiveCaption("");
                        lastSpokenTextRef.current = "";
                        if (!liveMode) setState("idle");
                        engineRef.current?.pulse();
                      }}
                      aria-label="Clear transcript"
                      className="flex h-7 items-center gap-1 rounded-full px-2.5 text-[11px] text-white/55 transition hover:bg-white/10 hover:text-white"
                    >
                      <Trash2 className="h-3 w-3" />
                      <span>Clear</span>
                    </button>
                  )}
                  <button
                    type="button"
                    onClick={() => setChatExpanded(false)}
                    aria-label="Close transcript"
                    className="flex h-7 w-7 items-center justify-center rounded-full text-white/55 transition hover:bg-white/10 hover:text-white"
                  >
                    <X className="h-3.5 w-3.5" />
                  </button>
                </div>
              </div>

              <div className="flex-1 space-y-2.5 overflow-y-auto p-3.5 [scrollbar-width:thin]">
                {messages.length === 0 ? (
                  <p className="py-6 text-center text-xs text-white/45">
                    Start talking or type a prompt—your conversation appears here.
                  </p>
                ) : (
                  messages.map((msg) => (
                    <div
                      key={msg.id}
                      className={`flex flex-col ${msg.role === "user" ? "items-end" : "items-start"}`}
                    >
                      <div
                        className={`group relative max-w-[86%] whitespace-pre-wrap rounded-2xl px-3.5 py-2.5 text-[13.5px] leading-relaxed ${
                          msg.role === "user"
                            ? "bg-white/14 text-white"
                            : msg.phase === "error"
                              ? "border border-red-400/25 bg-red-950/40 text-red-100"
                              : "border border-white/[0.08] bg-white/[0.04] text-white/90"
                        }`}
                      >
                        {msg.content || (
                          <span className="inline-flex items-center gap-1.5 text-white/55">
                            <Sparkles className="h-3.5 w-3.5 animate-pulse text-sky-300" />
                            <span>Thinking…</span>
                          </span>
                        )}
                      </div>
                      {msg.role === "assistant" && msg.content && (
                        <div className="mt-1 flex items-center gap-2 px-1">
                          {msg.phase && (
                            <span className="text-[10px] tracking-wider text-white/35 uppercase">
                              {msg.phase}
                            </span>
                          )}
                          <button
                            type="button"
                            onClick={() => copyMessage(msg.id, msg.content)}
                            className="inline-flex items-center gap-1 text-[10px] text-white/40 transition hover:text-white/80"
                          >
                            {copiedId === msg.id ? (
                              <>
                                <Check className="h-2.5 w-2.5 text-sky-300" />
                                <span>Copied</span>
                              </>
                            ) : (
                              <>
                                <Copy className="h-2.5 w-2.5" />
                                <span>Copy</span>
                              </>
                            )}
                          </button>
                        </div>
                      )}
                    </div>
                  ))
                )}
                <div ref={messagesEndRef} />
              </div>
            </div>
          </div>
        )}
      </main>

      {/* Bottom Flagship Control Dock */}
      <footer className="relative z-20 flex w-full shrink-0 flex-col items-center gap-3 px-3 pt-1 pb-[max(1.1rem,env(safe-area-inset-bottom))] sm:px-5 sm:pb-6">
        {statusNotice && (
          <p className="max-w-md rounded-2xl border border-white/10 bg-zinc-950/85 px-3.5 py-1.5 text-center text-[11px] leading-relaxed text-white/75 backdrop-blur-md">
            {statusNotice}
          </p>
        )}

        {/* 12-State Visual Lab Tray */}
        {showStates && (
          <div className="flex w-full max-w-2xl flex-col items-center gap-1.5 rounded-3xl border border-white/12 bg-zinc-950/85 p-3 shadow-[0_12px_40px_rgba(0,0,0,0.8)] backdrop-blur-2xl">
            <p className="max-w-md px-2 text-center text-[11px] text-white/55">
              {currentMeta.note}
            </p>
            <div
              role="radiogroup"
              aria-label="Agent state"
              className="flex w-full max-w-full flex-nowrap items-center gap-1 overflow-x-auto scroll-px-3 py-0.5 [scrollbar-width:none] [&::-webkit-scrollbar]:hidden sm:flex-wrap sm:justify-center sm:overflow-visible"
            >
              {PARTICLE_AGENT_STATES.map((item) => (
                <button
                  key={item.id}
                  id={`state-${item.id}`}
                  type="button"
                  role="radio"
                  aria-checked={state === item.id}
                  title={item.note}
                  onClick={(event) => selectState(item.id, event.currentTarget)}
                  className={`min-h-[36px] shrink-0 whitespace-nowrap rounded-full px-3.5 py-1.5 text-xs font-medium transition-all active:scale-95 ${
                    state === item.id
                      ? "bg-white text-black shadow-sm"
                      : "bg-white/[0.05] text-white/65 hover:bg-white/10 hover:text-white"
                  }`}
                >
                  {item.label}
                </button>
              ))}
            </div>
          </div>
        )}

        {/* Starter Prompt Pills (when idle with empty chat) */}
        {!showKeyboard && !showStates && !liveMode && messages.length === 0 && (
          <div className="flex w-full max-w-xl flex-nowrap items-center gap-1.5 overflow-x-auto px-1 [scrollbar-width:none] [&::-webkit-scrollbar]:hidden sm:flex-wrap sm:justify-center">
            {STARTER_PROMPTS.map((phrase) => (
              <button
                key={phrase}
                type="button"
                disabled={isBusy}
                onClick={() => void sendMessage(phrase)}
                className="shrink-0 whitespace-nowrap rounded-full border border-white/10 bg-white/[0.04] px-3.5 py-1.5 text-xs text-white/75 backdrop-blur-md transition hover:border-white/25 hover:bg-white/10 hover:text-white active:scale-95 disabled:opacity-40"
              >
                {phrase}
              </button>
            ))}
          </div>
        )}

        {/* Primary Floating Glass Capsule vs Keyboard Composer */}
        {!showKeyboard ? (
          <div className="flex items-center gap-2.5 rounded-full border border-white/12 bg-zinc-950/80 p-1.5 shadow-[0_12px_48px_rgba(0,0,0,0.85)] backdrop-blur-2xl">
            <button
              type="button"
              onClick={() => {
                setShowKeyboard(true);
                setShowStates(false);
              }}
              aria-label="Open keyboard"
              title="Type instead"
              className="flex h-11 w-11 items-center justify-center rounded-full bg-white/[0.06] text-white/75 transition hover:bg-white/14 hover:text-white active:scale-95"
            >
              <Keyboard className="h-[18px] w-[18px]" />
            </button>

            <button
              type="button"
              onClick={() => void toggleLiveMode()}
              aria-label={liveMode ? "End live session" : "Go Live"}
              className={`flex h-12 items-center gap-2.5 rounded-full px-6 text-[13.5px] font-semibold tracking-[-0.01em] transition-all active:scale-95 ${
                liveMode
                  ? "bg-red-500 text-white shadow-[0_0_28px_rgba(239,68,68,0.4)] hover:bg-red-400"
                  : "bg-gradient-to-r from-white via-sky-50 to-indigo-100 text-zinc-950 shadow-[0_0_28px_rgba(147,197,253,0.3)] hover:brightness-105"
              }`}
            >
              {liveMode ? (
                <>
                  <PhoneOff className="h-[18px] w-[18px]" />
                  <span>End Live</span>
                </>
              ) : (
                <>
                  <AudioLines className="h-[18px] w-[18px]" />
                  <span>Go Live</span>
                </>
              )}
            </button>

            <button
              type="button"
              onClick={() => {
                if (isSpeaking) {
                  interruptAndListen();
                } else if (liveMode) {
                  const next = !ttsEnabled;
                  setTtsEnabled(next);
                  if (!next) stopSpeaking();
                } else {
                  void toggleMic();
                }
              }}
              aria-label={
                isSpeaking
                  ? "Interrupt speaking"
                  : liveMode
                    ? ttsEnabled
                      ? "Mute audio"
                      : "Unmute audio"
                    : isListeningMic
                      ? "Stop microphone"
                      : "Push to talk"
              }
              title={
                isSpeaking
                  ? "Interrupt"
                  : liveMode
                    ? ttsEnabled
                      ? "Mute voice"
                      : "Unmute voice"
                    : "Push to talk"
              }
              className={`flex h-11 w-11 items-center justify-center rounded-full transition active:scale-95 ${
                isListeningMic
                  ? "bg-sky-400 text-black shadow-[0_0_20px_rgba(56,189,248,0.45)]"
                  : isSpeaking
                    ? "bg-white/15 text-sky-200 hover:bg-white/25"
                    : "bg-white/[0.06] text-white/75 hover:bg-white/14 hover:text-white"
              }`}
            >
              {isSpeaking ? (
                <Hand className="h-[18px] w-[18px]" />
              ) : liveMode ? (
                ttsEnabled ? (
                  <Volume2 className="h-[18px] w-[18px]" />
                ) : (
                  <VolumeX className="h-[18px] w-[18px]" />
                )
              ) : isListeningMic ? (
                <MicOff className="h-[18px] w-[18px]" />
              ) : (
                <Mic className="h-[18px] w-[18px]" />
              )}
            </button>
          </div>
        ) : (
          <form
            onSubmit={(e) => {
              e.preventDefault();
              void sendMessage();
            }}
            className="flex w-full max-w-xl items-center gap-1.5 rounded-full border border-white/15 bg-zinc-950/85 p-1.5 shadow-[0_12px_40px_rgba(0,0,0,0.8)] backdrop-blur-2xl focus-within:border-sky-400/40"
          >
            <button
              type="button"
              onClick={() => setShowKeyboard(false)}
              aria-label="Switch to Live Voice"
              title="Back to Live Voice"
              className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-white/[0.06] text-white/75 transition hover:bg-white/15 hover:text-white active:scale-95"
            >
              <AudioLines className="h-4 w-4" />
            </button>

            <input
              type="text"
              value={input}
              onFocus={() => {
                window.clearTimeout(sleepTimerRef.current);
                if (!isBusy && !isListeningMic) setState("listening");
              }}
              onBlur={() => {
                if (!isBusy && !isListeningMic && !input.trim()) {
                  setState("idle");
                  resetSleepTimer();
                }
              }}
              onChange={(e) => {
                const val = e.target.value;
                setInput(val);
                if (!isBusy && !isListeningMic) {
                  setState(val.trim() ? "listening" : "idle");
                  engineRef.current?.ripple(0.55);
                }
              }}
              placeholder="Ask Dark AI anything…"
              className="min-w-0 flex-1 bg-transparent px-2.5 text-base text-white placeholder:text-white/40 focus:outline-none sm:text-sm"
            />

            <button
              type="submit"
              disabled={isBusy || !input.trim()}
              aria-label="Send message"
              className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-white text-black transition hover:bg-white/90 active:scale-95 disabled:bg-white/15 disabled:text-white/35"
            >
              <ArrowUp className="h-4 w-4" />
            </button>
          </form>
        )}
      </footer>

      {/* Engine & Voice Settings Modal */}
      {showApiModal && (
        <div
          className="fixed inset-0 z-50 flex items-end justify-center bg-black/75 p-3 backdrop-blur-md sm:items-center sm:p-4"
          onClick={() => setShowApiModal(false)}
        >
          <div
            className="w-full max-w-sm rounded-3xl border border-white/12 bg-zinc-950 p-5 shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="mb-4 flex items-center justify-between">
              <div className="flex items-center gap-2">
                <SparkEmblem active={Boolean(apiKey)} />
                <h2 className="text-sm font-semibold tracking-[-0.01em] text-white">
                  Engine & Voice
                </h2>
              </div>
              <button
                type="button"
                onClick={() => setShowApiModal(false)}
                aria-label="Close settings"
                className="flex h-8 w-8 items-center justify-center rounded-full text-white/55 hover:bg-white/10 hover:text-white"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <div className="mb-4">
              <label className="mb-2 block text-[11px] font-medium tracking-wider text-white/50 uppercase">
                Voice Pace
              </label>
              <div className="grid grid-cols-3 gap-1.5 rounded-2xl border border-white/10 bg-black p-1">
                {[
                  { label: "Calm", rate: 0.92 },
                  { label: "Natural", rate: 1.04 },
                  { label: "Brisk", rate: 1.18 },
                ].map((opt) => (
                  <button
                    key={opt.label}
                    type="button"
                    onClick={() => setSpeechRate(opt.rate)}
                    className={`rounded-xl py-2 text-xs font-medium transition ${
                      speechRate === opt.rate
                        ? "bg-white text-black"
                        : "text-white/60 hover:text-white"
                    }`}
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
            </div>

            <div className="mb-4 flex items-center justify-between rounded-2xl border border-white/10 bg-black px-3.5 py-2.5">
              <div>
                <p className="text-xs font-medium text-white">Spoken Replies</p>
                <p className="text-[11px] text-white/45">Real device speech output</p>
              </div>
              <button
                type="button"
                onClick={() => {
                  const next = !ttsEnabled;
                  setTtsEnabled(next);
                  if (!next) stopSpeaking();
                }}
                aria-pressed={ttsEnabled}
                className={`rounded-full px-3 py-1 text-xs font-medium transition ${
                  ttsEnabled
                    ? "bg-sky-400/20 text-sky-200 ring-1 ring-sky-400/40"
                    : "bg-white/10 text-white/55"
                }`}
              >
                {ttsEnabled ? "On" : "Muted"}
              </button>
            </div>

            <div className="mb-4">
              <label className="mb-1.5 block text-[11px] font-medium tracking-wider text-white/50 uppercase">
                Gemini API Key (For Real AI)
              </label>
              <p className="mb-2 text-[11px] leading-relaxed text-white/50">
                Paste a Gemini API key to connect live{" "}
                <code className="text-white/75">gemini-2.5-flash</code>—stored
                only in your browser.
              </p>
              <input
                type="password"
                value={apiKeyDraft}
                onChange={(e) => setApiKeyDraft(e.target.value)}
                placeholder="AIza..."
                className="w-full rounded-2xl border border-white/12 bg-black px-3.5 py-2.5 text-base text-white placeholder:text-white/30 focus:border-sky-400/50 focus:outline-none sm:text-sm"
              />
            </div>

            <div className="flex items-center justify-end gap-2">
              {apiKey && (
                <button
                  type="button"
                  onClick={() => {
                    setApiKeyDraft("");
                    setApiKey("");
                    try {
                      window.localStorage.removeItem(API_KEY_STORAGE);
                    } catch {
                      // ignore
                    }
                    setShowApiModal(false);
                    setStatusNotice("Switched to Offline Basic mode.");
                  }}
                  className="mr-auto rounded-full px-3 py-2 text-xs text-red-300 hover:bg-red-500/10"
                >
                  Clear key
                </button>
              )}
              <button
                type="button"
                onClick={() => setShowApiModal(false)}
                className="rounded-full border border-white/10 px-4 py-2 text-xs font-medium text-white/70 hover:text-white"
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={saveApiKey}
                className="rounded-full bg-white px-5 py-2 text-xs font-semibold text-black hover:bg-white/90"
              >
                Save
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
