// Renders og/card.html to public/og.jpg with Playwright (not a dependency of
// the site: run it where Playwright is already installed).
const { chromium } = require('playwright')
const path = require('path')
;(async () => {
  const b = await chromium.launch()
  const p = await b.newPage({ viewport: { width: 1200, height: 630 } })
  await p.goto('file://' + path.join(__dirname, 'card.html'))
  await p.screenshot({ path: path.join(__dirname, '..', 'public', 'og.jpg'), quality: 85 })
  await b.close()
})()
