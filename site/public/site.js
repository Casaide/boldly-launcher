// The site's only script: Boldly's moving lines behind the top of a page, and
// the gallery's Try on my phone and Copy buttons. Nothing is sent anywhere.
'use strict'

// ---- The lines ----
// The same flow as the launcher's home (Drift.kt): every line slips along
// itself in slow waves that travel up and to the right, and a touch sends an
// extra slip out from the finger. Stops off screen, in a hidden tab, and
// never starts when the device asks for less motion.

const FRAG = `
precision highp float;
uniform sampler2D img;
uniform vec2 size;
uniform vec2 pic;
uniform vec2 focus;
uniform vec3 flow;
uniform float t;
uniform vec3 rip;
uniform vec4 feel;
uniform float settle;

vec4 look(vec2 p) {
  float s = max(size.x / pic.x, size.y / pic.y);
  vec2 off = (size - pic * s) * focus;
  return texture2D(img, clamp((p - off) / (pic * s), 0.0, 1.0));
}

void main() {
  vec2 p = vec2(gl_FragCoord.x, size.y - gl_FragCoord.y);
  vec2 dir = vec2(0.866, -0.5);
  vec2 nrm = vec2(0.5, 0.866);
  float u = dot(p, dir);
  float v = dot(p, nrm);
  float strength = 0.65 + 0.35 * sin(v * 0.013 + t * flow.z);
  float slip = flow.x * strength * sin(u * 0.034 + v * 0.006 - t * flow.y);

  vec2 r = p - rip.xy;
  float along = dot(r, dir);
  float across = dot(r, nrm);
  float age = rip.z;
  float d = (along - age * feel.y) / feel.z;
  float side = exp(-abs(across) / feel.w) * exp(-max(0.0, -along) / feel.z);
  float ease = smoothstep(0.0, 0.35, age) * (1.0 - smoothstep(settle * 0.45, settle, age));
  slip += feel.x * exp(-d * d) * side * ease;
  gl_FragColor = look(p - dir * slip);
}`

function strands(box) {
  const still = matchMedia('(prefers-reduced-motion: reduce)')
  const dark = matchMedia('(prefers-color-scheme: dark)')
  const canvas = document.createElement('canvas')
  canvas.setAttribute('aria-hidden', 'true')
  const gl = canvas.getContext('webgl', { alpha: false, antialias: false, premultipliedAlpha: false })
  if (!gl) return
  box.append(canvas)

  const shader = (type, src) => {
    const s = gl.createShader(type)
    gl.shaderSource(s, src)
    gl.compileShader(s)
    return s
  }
  const prog = gl.createProgram()
  gl.attachShader(prog, shader(gl.VERTEX_SHADER, 'attribute vec2 a; void main() { gl_Position = vec4(a, 0.0, 1.0); }'))
  gl.attachShader(prog, shader(gl.FRAGMENT_SHADER, FRAG))
  gl.linkProgram(prog)
  if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) return canvas.remove()
  gl.useProgram(prog)
  gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer())
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW)
  gl.enableVertexAttribArray(0)
  gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0)
  const at = {}
  for (const n of ['size', 'pic', 'focus', 'flow', 't', 'rip', 'feel', 'settle']) at[n] = gl.getUniformLocation(prog, n)

  const tex = gl.createTexture()
  gl.bindTexture(gl.TEXTURE_2D, tex)
  for (const [k, v] of [[gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE], [gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR]]) gl.texParameteri(gl.TEXTURE_2D, k, v)
  let pic = null
  function load() {
    const img = box.querySelector(dark.matches ? '.night' : '.day')
    const use = () => {
      gl.bindTexture(gl.TEXTURE_2D, tex)
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGB, gl.RGB, gl.UNSIGNED_BYTE, img)
      pic = [img.naturalWidth, img.naturalHeight]
      wake()
    }
    if (img.complete && img.naturalWidth) use()
    else img.addEventListener('load', use, { once: true })
  }

  // The gentle feel: 5 px of flow, a wave every 10 s; a touch slips 8 px.
  const waves = 6
  const flow = [5, (2 * Math.PI * waves) / 60, (2 * Math.PI * Math.max(1, waves / 3)) / 60]
  const feel = [8, 140, 110, 120]
  const settle = 2.5
  let t = 0
  let last = 0
  let level = 0
  let rip = [0, 0, 99]
  let seen = true
  let running = false
  let scale = 1

  function fit() {
    scale = Math.min(devicePixelRatio || 1, 2)
    const w = Math.round(canvas.clientWidth * scale)
    const h = Math.round(canvas.clientHeight * scale)
    if (canvas.width !== w || canvas.height !== h) {
      canvas.width = w
      canvas.height = h
      gl.viewport(0, 0, w, h)
    }
  }

  function frame(now) {
    if (!running) return
    const dt = last ? Math.min((now - last) / 1000, 0.05) : 0
    last = now
    t = (t + dt) % 60
    rip[2] += dt
    const go = seen && !document.hidden && !still.matches
    level = go ? Math.min(1, level + dt / 0.6) : Math.max(0, level - dt / 0.3)
    if (!go && level === 0) {
      running = false
      return
    }
    fit()
    gl.uniform2f(at.size, canvas.width, canvas.height)
    gl.uniform2f(at.pic, pic[0], pic[1])
    gl.uniform2f(at.focus, 0.7, 0.6)
    gl.uniform3f(at.flow, flow[0] * level * scale, flow[1], flow[2])
    gl.uniform1f(at.t, t)
    gl.uniform3f(at.rip, rip[0] * scale, rip[1] * scale, rip[2])
    gl.uniform4f(at.feel, feel[0] * level * scale, feel[1] * scale, feel[2] * scale, feel[3] * scale)
    gl.uniform1f(at.settle, settle)
    gl.drawArrays(gl.TRIANGLES, 0, 3)
    box.classList.add('moving')
    // The calm flow at about 30 frames a second; a touch at full rate.
    if (rip[2] < settle || level < 1) requestAnimationFrame(frame)
    else setTimeout(() => requestAnimationFrame(frame), 30)
  }

  function wake() {
    if (running || !pic || still.matches) return
    running = true
    last = 0
    requestAnimationFrame(frame)
  }

  new IntersectionObserver(([e]) => {
    seen = e.isIntersecting
    if (seen) wake()
  }).observe(box)
  document.addEventListener('visibilitychange', wake)
  still.addEventListener('change', () => (still.matches ? box.classList.remove('moving') : wake()))
  dark.addEventListener('change', load)

  // A touch or a pointer passing over the lines sends a slip out from there.
  const hero = box.parentElement
  const touch = (e) => {
    if (rip[2] < settle * 0.6 && e.type === 'pointermove') return
    const r = canvas.getBoundingClientRect()
    rip = [e.clientX - r.left, e.clientY - r.top, 0]
    wake()
  }
  hero.addEventListener('pointerdown', touch, { passive: true })
  hero.addEventListener('pointermove', touch, { passive: true })
  load()
}

document.querySelectorAll('[data-strands]').forEach(strands)

// ---- Try on my phone, Copy ----

function toast(text) {
  document.querySelector('.toast')?.remove()
  const el = document.createElement('p')
  el.className = 'toast'
  el.setAttribute('role', 'status')
  el.textContent = text
  document.body.append(el)
  setTimeout(() => el.remove(), 4500)
}

const answer = (url) => fetch(url).then((r) => r.text())

async function copy(url) {
  const text = await answer(url)
  await navigator.clipboard.writeText(text)
  toast('Copied. Open Boldly and tap Use what you copied.')
}

document.addEventListener('click', async (e) => {
  const share = e.target.closest('[data-share]')
  const cp = e.target.closest('[data-copy]')
  try {
    if (share) {
      const text = await answer(share.dataset.share)
      if (navigator.share) {
        try {
          await navigator.share({ title: share.dataset.title, text })
        } catch (err) {
          if (err.name !== 'AbortError') throw err
        }
      } else {
        await navigator.clipboard.writeText(text)
        toast('Copied. On your phone, open Boldly and tap Use what you copied.')
      }
    } else if (cp) await copy(cp.dataset.copy)
  } catch {
    toast('That didn’t work here. Long-press the file above to copy it.')
  }
})
