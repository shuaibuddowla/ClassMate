"use client";

import { useEffect, useRef } from "react";

interface Particle {
  ox: number;
  oy: number;
  x: number;
  y: number;
  vx: number;
  vy: number;
  len: number;
  thick: number;
  angle: number;
  colorLight: string;
  colorDark: string;
  alpha: number;
  phase: number;
}

const PALETTE: [string, string][] = [
  ["#4f46e5", "#818cf8"], // indigo
  ["#2563eb", "#60a5fa"], // royal blue
  ["#0ea5e9", "#38bdf8"], // sky
  ["#8b5cf6", "#a78bfa"], // violet
  ["#10b981", "#34d399"], // emerald
  ["#f43f5e", "#fb7185"], // rose
];

/**
 * Google Antigravity-style interactive magnetic particle field:
 * Weightless capsule dashes rest in a calm atmospheric lattice and
 * smoothly repel, rotate, and bloom into a magnetic halo around the cursor,
 * springing back softly with zero-gravity damping.
 */
export function LandingInteractiveCanvas() {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;

    const ctx = canvas.getContext("2d");
    if (!ctx) return;

    let rafId = 0;
    let width = 0;
    let height = 0;
    let t = 0;
    let isDark = document.documentElement.getAttribute("data-theme") === "dark";

    const mouse = { x: -9999, y: -9999, active: false };
    const particles: Particle[] = [];

    const buildGrid = () => {
      particles.length = 0;
      const gap = Math.max(46, Math.min(64, Math.floor(Math.min(width, height) / 14)));
      const cols = Math.ceil(width / gap) + 1;
      const rows = Math.ceil(height / gap) + 1;

      for (let r = 0; r < rows; r++) {
        for (let c = 0; c < cols; c++) {
          const jitterX = (Math.random() - 0.5) * gap * 0.45;
          const jitterY = (Math.random() - 0.5) * gap * 0.45;
          const ox = c * gap + jitterX;
          const oy = r * gap + jitterY;
          const [colorLight, colorDark] = PALETTE[Math.floor(Math.random() * PALETTE.length)];
          particles.push({
            ox,
            oy,
            x: ox,
            y: oy,
            vx: 0,
            vy: 0,
            len: 6 + Math.random() * 8,
            thick: 2.2 + Math.random() * 1.4,
            angle: Math.random() * Math.PI * 2,
            colorLight,
            colorDark,
            alpha: 0.28 + Math.random() * 0.44,
            phase: Math.random() * Math.PI * 2,
          });
        }
      }
    };

    const resize = () => {
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      width = window.innerWidth;
      height = window.innerHeight;
      canvas.width = Math.floor(width * dpr);
      canvas.height = Math.floor(height * dpr);
      canvas.style.width = `${width}px`;
      canvas.style.height = `${height}px`;
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      buildGrid();
    };

    const onMouseMove = (e: MouseEvent) => {
      mouse.x = e.clientX;
      mouse.y = e.clientY;
      mouse.active = true;
    };

    const onMouseLeave = () => {
      mouse.active = false;
      mouse.x = -9999;
      mouse.y = -9999;
    };

    const observer = new MutationObserver(() => {
      isDark = document.documentElement.getAttribute("data-theme") === "dark";
    });
    observer.observe(document.documentElement, {
      attributes: true,
      attributeFilter: ["data-theme"],
    });

    resize();
    window.addEventListener("resize", resize);
    window.addEventListener("mousemove", onMouseMove, { passive: true });
    document.addEventListener("mouseleave", onMouseLeave);

    const draw = () => {
      t += 0.016;
      ctx.clearRect(0, 0, width, height);

      const influenceRadius = 185;

      for (const p of particles) {
        // Gentle weightless ambient breathing around home origin
        const homeX = p.ox + Math.sin(t * 0.75 + p.phase) * 3.5;
        const homeY = p.oy + Math.cos(t * 0.65 + p.phase * 1.3) * 3.5;

        let targetScale = 1;
        let alphaBoost = 0;

        if (mouse.active) {
          const dx = p.x - mouse.x;
          const dy = p.y - mouse.y;
          const dist = Math.hypot(dx, dy);

          if (dist < influenceRadius && dist > 0.1) {
            const force = (1 - dist / influenceRadius);
            const ease = force * force;
            // Smooth radial magnetic push forming a clean Antigravity ring halo
            const push = ease * 34;
            const nx = dx / dist;
            const ny = dy / dist;
            p.vx += nx * push * 0.12;
            p.vy += ny * push * 0.12;

            // Aim capsule radially toward cursor like magnetic field lines
            const desiredAngle = Math.atan2(dy, dx);
            let diff = desiredAngle - p.angle;
            while (diff > Math.PI) diff -= Math.PI * 2;
            while (diff < -Math.PI) diff += Math.PI * 2;
            p.angle += diff * 0.22;

            targetScale = 1 + ease * 0.95;
            alphaBoost = ease * 0.55;
          } else {
            p.angle += 0.0025;
          }
        } else {
          p.angle += 0.0025;
        }

        // Spring back smoothly to resting home position
        p.vx += (homeX - p.x) * 0.065;
        p.vy += (homeY - p.y) * 0.065;
        p.vx *= 0.80;
        p.vy *= 0.80;
        p.x += p.vx;
        p.y += p.vy;

        const drawLen = p.len * targetScale;
        const a = Math.min(0.92, p.alpha * (alphaBoost > 0 ? 1 + alphaBoost : 0.42));
        if (a < 0.08) continue;

        ctx.save();
        ctx.translate(p.x, p.y);
        ctx.rotate(p.angle);
        ctx.globalAlpha = a;
        ctx.fillStyle = isDark ? p.colorDark : p.colorLight;
        ctx.beginPath();
        ctx.roundRect(-drawLen / 2, -p.thick / 2, drawLen, p.thick, p.thick / 2);
        ctx.fill();
        ctx.restore();
      }

      rafId = window.requestAnimationFrame(draw);
    };

    rafId = window.requestAnimationFrame(draw);

    return () => {
      window.cancelAnimationFrame(rafId);
      window.removeEventListener("resize", resize);
      window.removeEventListener("mousemove", onMouseMove);
      document.removeEventListener("mouseleave", onMouseLeave);
      observer.disconnect();
    };
  }, []);

  return (
    <canvas
      ref={canvasRef}
      className="cm-interactive-canvas"
      aria-hidden="true"
    />
  );
}
