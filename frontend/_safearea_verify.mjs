import { chromium } from 'playwright';

const browser = await chromium.launch();
const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, deviceScaleFactor: 2 });
const page = await ctx.newPage();
await page.goto('http://localhost:5173/login');
await page.waitForTimeout(1500);

// Patient register view (longest form, most likely to clip)
await page.locator('.segmented-control-mode .el-radio-button__inner', { hasText: '快速注册' }).first().click();
await page.waitForTimeout(800);

const probe = await page.evaluate(() => {
  const mc = document.querySelector('.morph-container.is-mobile-mockup');
  const scroll = document.querySelector('.is-mobile-mockup .phone-scroll');
  const panel = document.querySelector('.is-mobile-mockup .form-panel');
  const frame = document.querySelector('.is-mobile-mockup .phone-frame');
  const screen = document.querySelector('.is-mobile-mockup .phone-screen');
  const r = mc.getBoundingClientRect();
  const sr = scroll.getBoundingClientRect();
  const pr = panel.getBoundingClientRect();
  const fr = frame.getBoundingClientRect();
  const scr = screen.getBoundingClientRect();
  const before = getComputedStyle(mc, '::before');
  const after = getComputedStyle(mc, '::after');
  const islandTop = parseFloat(before.top);
  const islandH = parseFloat(before.height);
  const islandBottom = islandTop + islandH;
  const homeBottom = parseFloat(after.bottom);
  const homeH = parseFloat(after.height);
  const homeTopFromBottom = homeBottom + homeH; // distance from bottom edge of padding box
  const panelStyle = getComputedStyle(panel);
  const paddingTop = parseFloat(panelStyle.paddingTop);
  const paddingBottom = parseFloat(panelStyle.paddingBottom);
  const paddingLeft = parseFloat(panelStyle.paddingLeft);
  // scroll container info
  return {
    morphOverflow: getComputedStyle(mc).overflow,
    morphOverflowY: getComputedStyle(mc).overflowY,
    scrollOverflowY: getComputedStyle(scroll).overflowY,
    scrollH: scroll.scrollHeight,
    scrollClientH: scroll.clientHeight,
    canScroll: scroll.scrollHeight > scroll.clientHeight,
    frameH: fr.height,
    screenH: scr.height,
    islandTopFromBorder: islandTop,
    islandBottomFromBorder: islandBottom,
    titleGapFromIsland: paddingTop - islandBottom,
    homeIndicatorFromBottom: homeBottom,
    homeIndicatorHeight: homeH,
    homeOccupiesBottom: homeTopFromBottom,
    panelPaddingTop: paddingTop,
    panelPaddingBottom: paddingBottom,
    panelPaddingLeft: paddingLeft,
    panelBottomClearsHome: paddingBottom - homeTopFromBottom,
    morphH: r.height, morphW: r.width,
    bodyRatio: (r.height / r.width).toFixed(4)
  };
});
console.log(JSON.stringify(probe, null, 2));

// Now scroll to bottom and check if last element (submit button) is fully visible above home indicator
await page.evaluate(() => {
  document.querySelector('.is-mobile-mockup .phone-scroll').scrollTop = 999999;
});
await page.waitForTimeout(400);
const scrollProbe = await page.evaluate(() => {
  const scroll = document.querySelector('.is-mobile-mockup .phone-scroll');
  const btn = document.querySelector('.is-mobile-mockup .login-submit');
  const sr = scroll.getBoundingClientRect();
  const br = btn.getBoundingClientRect();
  const mc = document.querySelector('.morph-container.is-mobile-mockup');
  const after = getComputedStyle(mc, '::after');
  const homeBottom = parseFloat(after.bottom);
  const homeH = parseFloat(after.height);
  const mcR = mc.getBoundingClientRect();
  // home indicator top edge in viewport coords:
  const homeTopY = mcR.bottom - 12 - homeBottom - homeH; // 12px border
  const homeBottomY = mcR.bottom - 12 - homeBottom;
  return {
    scrollTop: scroll.scrollTop,
    scrollViewportBottom: sr.bottom,
    btnTop: br.top,
    btnBottom: br.bottom,
    homeIndicatorTopY: homeTopY,
    homeIndicatorBottomY: homeBottomY,
    btnAboveHome: br.bottom <= homeTopY,
    btnClearance: homeTopY - br.bottom
  };
});
console.log('SCROLL:', JSON.stringify(scrollProbe, null, 2));

await browser.close();
