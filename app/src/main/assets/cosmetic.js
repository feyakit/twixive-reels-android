(function () {
  if (window.__twixiveAdblockInjected) return;
  window.__twixiveAdblockInjected = true;

  // 1. Block popup / popunder attempts via window.open
  try {
    const noop = function () { return null; };
    Object.defineProperty(window, 'open', {
      value: noop,
      writable: false,
      configurable: false
    });
  } catch (e) {
    window.open = function () { return null; };
  }

  // 2. Inject cosmetic CSS rules to hide common ad slots without breaking reels videos
  const CSS_RULES = `
    ins.adsbygoogle,
    [id^="div-gpt-ad"],
    [id^="google_ads_iframe"],
    [id*="ad-container"],
    [id*="ad_container"],
    [id*="ad-banner"],
    [id*="ad_banner"],
    [class*="ad-container"],
    [class*="ad_container"],
    [class*="ad-banner"],
    [class*="ad_banner"],
    [class*="ad-slot"],
    [class*="ad_slot"],
    [class*="ad-wrapper"],
    [class*="ad_wrapper"],
    [class*="ad-box"],
    [class*="ad_box"],
    [class*="admax"],
    [class*="shinobi"],
    [class*="floating-ad"],
    [class*="sticky-ad"],
    [class*="popup-ad"],
    [class*="interstitial"],
    [data-ad-slot],
    [data-ad-client],
    [data-testid*="ad"],
    iframe[src*="doubleclick"],
    iframe[src*="googlesyndication"],
    iframe[src*="exoclick"],
    iframe[src*="exosrv"],
    iframe[src*="realsrv"],
    iframe[src*="magsrv"],
    iframe[src*="juicyads"],
    iframe[src*="trafficjunky"],
    iframe[src*="trafficstars"],
    iframe[src*="adsterra"],
    iframe[src*="popads"],
    iframe[src*="popcash"],
    iframe[src*="shinobi.jp"],
    iframe[src*="i-mobile.co.jp"],
    iframe[src*="ad-stir.com"],
    iframe[src*="genieesspv.jp"],
    iframe[src*="fam-ad.com"],
    iframe[src*="a8.net"],
    a[href*="exoclick"],
    a[href*="juicyads"],
    a[href*="trafficjunky"],
    a[href*="trafficstars"],
    a[href*="adsterra"],
    a[href*="highperformanceformat"],
    a[href*="profitablegatecpm"],
    a[href*="clickadu"],
    a[href*="a8.net"],
    a[href*="fam-ad.com"],
    a[href*="accesstrade.net"] {
      display: none !important;
      visibility: hidden !important;
      height: 0 !important;
      min-height: 0 !important;
      max-height: 0 !important;
      margin: 0 !important;
      padding: 0 !important;
      overflow: hidden !important;
      pointer-events: none !important;
    }
  `;

  function injectStyle() {
    if (document.getElementById('__twixive_adblock_css')) return;
    const style = document.createElement('style');
    style.id = '__twixive_adblock_css';
    style.textContent = CSS_RULES;
    (document.head || document.documentElement).appendChild(style);
  }

  const AD_HOST_KEYWORDS = [
    'doubleclick', 'googlesyndication', 'exoclick', 'exosrv', 'realsrv',
    'magsrv', 'juicyads', 'trafficjunky', 'trafficstars', 'tsyndicate',
    'adsterra', 'highperformanceformat', 'profitablegatecpm', 'monetag',
    'propellerads', 'popads', 'popcash', 'clickadu', 'hilltopads',
    'shinobi.jp', 'i-mobile.co.jp', 'ad-stir.com', 'genieesspv.jp',
    'fam-ad.com', 'a8.net', 'accesstrade.net', 'valuecommerce.com',
    'nend.net', 'fluct.jp', 'microad.jp', 'zucks.net', 'bance.jp'
  ];

  function isAdUrl(url) {
    if (!url || typeof url !== 'string') return false;
    const lower = url.toLowerCase();
    for (let i = 0; i < AD_HOST_KEYWORDS.length; i++) {
      if (lower.indexOf(AD_HOST_KEYWORDS[i]) !== -1) return true;
    }
    return false;
  }

  function cleanNode(root) {
    if (!root || !root.querySelectorAll) return;

    // Remove ad scripts & iframes
    const iframes = root.querySelectorAll('iframe');
    for (let i = 0; i < iframes.length; i++) {
      const f = iframes[i];
      if (isAdUrl(f.src) || isAdUrl(f.getAttribute('data-src'))) {
        f.remove();
      }
    }

    // Remove suspicious transparent full-screen click-hijack overlays
    const links = root.querySelectorAll('a[target="_blank"]');
    for (let i = 0; i < links.length; i++) {
      const a = links[i];
      if (isAdUrl(a.href)) {
        a.style.setProperty('display', 'none', 'important');
        a.remove();
      }
    }

    // Remove obvious fixed/sticky ad overlay banners inserted outside video containers
    const videos = root.querySelectorAll('video');
    for (let i = 0; i < videos.length; i++) {
      const v = videos[i];
      if (!v.hasAttribute('playsinline')) v.setAttribute('playsinline', '');
      if (!v.hasAttribute('webkit-playsinline')) v.setAttribute('webkit-playsinline', '');
    }
  }

  // Block click hijacks on ad URLs at capture phase
  document.addEventListener('click', function (e) {
    let el = e.target;
    while (el && el !== document) {
      if (el.tagName === 'A' && isAdUrl(el.href)) {
        e.preventDefault();
        e.stopPropagation();
        el.remove();
        return false;
      }
      el = el.parentElement;
    }
  }, true);

  injectStyle();
  cleanNode(document);

  let scheduled = false;
  const observer = new MutationObserver(function () {
    if (scheduled) return;
    scheduled = true;
    requestAnimationFrame(function () {
      scheduled = false;
      injectStyle();
      cleanNode(document);
    });
  });

  if (document.documentElement) {
    observer.observe(document.documentElement, {
      childList: true,
      subtree: true
    });
  }
})();
