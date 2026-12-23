(function () {
  if (window.__twixiveAdblockInjected) return;
  window.__twixiveAdblockInjected = true;

  // 1. Neutralize popup / popunder attempts while letting safe user links navigate
  function isSafePopupUrl(url) {
    if (!url || typeof url !== 'string') return false;
    try {
      const h = new URL(url, location.href).hostname.toLowerCase();
      return h === 'twixive.net' || h.endsWith('.twixive.net')
        || h === 'x.com' || h.endsWith('.x.com')
        || h === 'twitter.com' || h.endsWith('.twitter.com')
        || h === 't.co';
    } catch (e) {
      return false;
    }
  }
  try {
    const safeOpen = function (url) {
      if (isSafePopupUrl(url) && !isAdUrl(url)) {
        location.href = url;
      }
      return null;
    };
    Object.defineProperty(window, 'open', {
      value: safeOpen,
      writable: false,
      configurable: false
    });
  } catch (e) {
    window.open = function (url) {
      if (isSafePopupUrl(url) && !isAdUrl(url)) {
        location.href = url;
      }
      return null;
    };
  }

  // 2. Allowed hostnames for external link inspection inside DOM
  const SAFE_DOMAINS = [
    'twixive.net', 'twimg.com', 'x.com', 'twitter.com', 't.co'
  ];

  function getHost(url) {
    try {
      return new URL(url, location.href).hostname.toLowerCase();
    } catch (e) {
      return '';
    }
  }

  function isSafeHost(host) {
    if (!host) return true;
    for (let i = 0; i < SAFE_DOMAINS.length; i++) {
      const d = SAFE_DOMAINS[i];
      if (host === d || host.endsWith('.' + d)) return true;
    }
    return false;
  }

  const AD_KEYWORDS = [
    'partner-content', 'dsp-track', 'ssp-track', 'dsp-image', 'ad-delivery',
    'im-uid', 'infomark.png', 'bnc_ad_', 'toptoon.jp', 'cloudflareinsights',
    'doubleclick', 'googlesyndication', 'exoclick', 'exosrv', 'realsrv',
    'magsrv', 'pemsrv', 'orbsrv', 'wpnsrv', 'exdynsrv', 'juicyads',
    'trafficjunky', 'trafficstars', 'trafficfactory', 'tsyndicate',
    'adsterra', 'highperformanceformat', 'profitablegatecpm', 'monetag',
    'propellerads', 'popads', 'popcash', 'clickadu', 'hilltopads',
    'shinobi.jp', 'i-mobile.co.jp', 'ad-stir.com', 'genieesspv.jp',
    'gmossp-sp.jp', 'fam-ad.com', 'a8.net', 'accesstrade.net',
    'valuecommerce.com', 'afi-b.com', 'app-adforce.jp', 'adlantis.jp',
    'nend.net', 'fluct.jp', 'microad.jp', 'zucks.net', 'bance.jp',
    'stripchat', 'chaturbate', 'bongacams', 'livejasmin', 'camsoda', 'cam4'
  ];

  function isAdUrl(url) {
    if (!url || typeof url !== 'string') return false;
    const lower = url.toLowerCase();
    for (let i = 0; i < AD_KEYWORDS.length; i++) {
      if (lower.indexOf(AD_KEYWORDS[i]) !== -1) return true;
    }
    return false;
  }

  // 3. Intercept dynamic creation of ad <script> and <iframe> elements
  const origAppend = Node.prototype.appendChild;
  Node.prototype.appendChild = function (node) {
    if (node && node.tagName) {
      const tag = node.tagName.toUpperCase();
      if (tag === 'IFRAME' || tag === 'SCRIPT') {
        const src = node.src || (node.getAttribute && (node.getAttribute('src') || node.getAttribute('data-src'))) || '';
        const host = getHost(src);
        if (src && (isAdUrl(src) || (tag === 'IFRAME' && host && !isSafeHost(host)))) {
          return node;
        }
      }
    }
    return origAppend.call(this, node);
  };

  // 4. Aggressive cosmetic CSS for banners, slots, iframes, and verified twixive.net Bance ads
  const CSS_RULES = `
    ins.adsbygoogle,
    [id^="bnc_ad_"],
    iframe[id^="bnc_ad_"],
    iframe[title="Sponsored content"],
    iframe[title*="Sponsored" i],
    iframe:not([src*="twixive.net"]):not([src*="twitter.com"]):not([src*="x.com"]),
    img[src*="partner-content"],
    img[src*="dsp-track"],
    img[src*="ssp-track"],
    img[src*="dsp-image"],
    img[src*="infomark.png"],
    a[href*="tr.dsp.bance.jp"],
    a[href*="service.bance.jp"],
    a[href*="toptoon.jp"],
    div[style*="z-index:99998"],
    div[style*="z-index: 99998"],
    div[style*="z-index:99999"],
    div[style*="z-index: 99999"],
    [id^="div-gpt-ad"],
    [id^="google_ads_iframe"],
    [id*="ad-container"], [id*="ad_container"],
    [id*="ad-banner"], [id*="ad_banner"],
    [id*="ad-slot"], [id*="ad_slot"],
    [id*="ad-wrap"], [id*="ad_wrap"],
    [id*="ad-box"], [id*="ad_box"],
    [id*="admax"], [id*="shinobi"],
    [id*="sponsor"], [id*="promo-banner"],
    [class*="ad-container"], [class*="ad_container"],
    [class*="ad-banner"], [class*="ad_banner"],
    [class*="ad-slot"], [class*="ad_slot"],
    [class*="ad-wrapper"], [class*="ad_wrapper"],
    [class*="ad-wrap"], [class*="ad_wrap"],
    [class*="ad-box"], [class*="ad_box"],
    [class*="ad-card"], [class*="ad_card"],
    [class*="ad-item"], [class*="ad_item"],
    [class*="ad-unit"], [class*="ad_unit"],
    [class*="ad-frame"], [class*="ad_frame"],
    [class*="ad-overlay"], [class*="ad_overlay"],
    [class*="ad-native"], [class*="ad_native"],
    [class*="admax"], [class*="shinobi"],
    [class*="floating-ad"], [class*="sticky-ad"],
    [class*="popup-ad"], [class*="interstitial"],
    [class*="sponsored"], [class*="pr-banner"],
    [class*="pr_banner"], [class*="pr-card"],
    [class*="pr-item"], [class*="affiliate"],
    [data-ad], [data-ad-slot], [data-ad-client],
    [data-ad-unit], [data-sponsor], [data-pr],
    [data-testid*="ad"],
    [aria-label*="広告"], [aria-label*="Sponsored"],
    a[rel~="sponsored"] {
      display: none !important;
      visibility: hidden !important;
      height: 0 !important;
      min-height: 0 !important;
      max-height: 0 !important;
      width: 0 !important;
      margin: 0 !important;
      padding: 0 !important;
      overflow: hidden !important;
      pointer-events: none !important;
    }

    /* Silky GPU-composited Reels transitions (VRAM-friendly for mobile WebView) */
    video {
      transform: translate3d(0, 0, 0) scale(1);
      backface-visibility: hidden;
      -webkit-backface-visibility: hidden;
      transition: transform 340ms cubic-bezier(0.16, 1, 0.3, 1),
                  opacity 280ms cubic-bezier(0.16, 1, 0.3, 1);
    }
    video.__tx-entering {
      transform: translate3d(0, 0, 0) scale(0.972);
      opacity: 0.86;
      will-change: transform, opacity;
    }
    video.__tx-settled {
      transform: translate3d(0, 0, 0) scale(1);
      opacity: 1;
      will-change: transform, opacity;
    }
    [class*="snap-y"], [style*="scroll-snap-type"] {
      -webkit-overflow-scrolling: touch;
      overscroll-behavior-y: contain;
    }
    [class*="snap-start"], [class*="snap-center"], [style*="scroll-snap-align"] {
      transform: translate3d(0, 0, 0);
      backface-visibility: hidden;
    }
    *::-webkit-scrollbar {
      display: none !important;
      width: 0 !important;
      height: 0 !important;
    }
    button, a {
      touch-action: manipulation;
      -webkit-tap-highlight-color: transparent;
    }
    html, body {
      overscroll-behavior-y: contain;
      touch-action: pan-y;
    }
  `;

  function injectStyle() {
    if (document.getElementById('__twixive_adblock_css')) return;
    const style = document.createElement('style');
    style.id = '__twixive_adblock_css';
    style.textContent = CSS_RULES;
    (document.head || document.documentElement).appendChild(style);
  }

  function hideElement(el) {
    if (!el || el === document.body || el === document.documentElement) return;
    el.style.setProperty('display', 'none', 'important');
    el.style.setProperty('visibility', 'hidden', 'important');
    el.style.setProperty('height', '0', 'important');
    el.style.setProperty('pointer-events', 'none', 'important');
  }

  function hasVideoInside(el) {
    return !!(el && el.querySelector && el.querySelector('video'));
  }

  // Detect small ad badge labels ("PR", "広告", "スポンサー", "AD", "Sponsored") inside cards
  const PR_BADGE_RE = /^(PR|AD|ADS|広告|スポンサー|Sponsored|Promotion|プロモーション)$/i;

  function cleanNode(root) {
    if (!root || !root.querySelectorAll) return;

    // 1) Remove ALL non-whitelisted iframes, bnc_ad_ mounts, and collapse their empty wrappers
    const bncNodes = root.querySelectorAll('[id^="bnc_ad_"], iframe[title*="Sponsored" i]');
    for (let i = 0; i < bncNodes.length; i++) {
      const node = bncNodes[i];
      if (!hasVideoInside(node)) {
        hideElement(node);
        let p = node.parentElement;
        for (let d = 0; d < 3 && p && p !== document.body; d++) {
          if (hasVideoInside(p)) break;
          const stAttr = (p.getAttribute('style') || '').toLowerCase();
          const cls = (typeof p.className === 'string' ? p.className : '').toLowerCase();
          if (stAttr.includes('height: 90px') || stAttr.includes('height:90px')
              || stAttr.includes('z-index:99998') || stAttr.includes('z-index: 99998')
              || stAttr.includes('z-index:99999') || stAttr.includes('z-index: 99999')
              || (cls.includes('justify-center') && cls.includes('overflow-hidden') && p.children.length === 1)) {
            hideElement(p);
          }
          p = p.parentElement;
        }
        node.remove();
      }
    }

    const iframes = root.querySelectorAll('iframe');
    for (let i = 0; i < iframes.length; i++) {
      const f = iframes[i];
      const src = f.src || f.getAttribute('data-src') || '';
      const host = getHost(src);
      if (!src || isAdUrl(src) || (host && !isSafeHost(host))) {
        f.remove();
      }
    }

    // 2) Hide anchors pointing to ad networks or non-safe external domains with banner images (checked once)
    const links = root.querySelectorAll('a[href]');
    for (let i = 0; i < links.length; i++) {
      const a = links[i];
      if (a.dataset && a.dataset.__txLinkDone) continue;
      if (a.dataset) a.dataset.__txLinkDone = '1';
      const href = a.href || '';
      if (!href || href.startsWith('javascript:') || href.startsWith('#')) continue;
      const host = getHost(href);
      if (isAdUrl(href)) {
        hideElement(a);
        continue;
      }
      if (a.target === '_blank' && host && !isSafeHost(host) && a.querySelector('img')) {
        if (!hasVideoInside(a)) {
          hideElement(a);
        }
      }
    }

    // 3) Hide feed cards / banners labeled "PR" / "広告" / "Sponsored" (checked once per node)
    const badges = root.querySelectorAll('span, div, p, small, label, em');
    for (let i = 0; i < badges.length; i++) {
      const b = badges[i];
      if (b.dataset && b.dataset.__txPrDone) continue;
      if (b.dataset) b.dataset.__txPrDone = '1';
      if (b.children.length > 0) continue;
      const txt = (b.textContent || '').trim();
      if (!txt || txt.length > 14 || !PR_BADGE_RE.test(txt)) continue;
      let container = b.parentElement;
      for (let depth = 0; depth < 4 && container && container !== document.body; depth++) {
        const cls = (container.className && typeof container.className === 'string') ? container.className.toLowerCase() : '';
        const hasExtLink = !!container.querySelector('a[target="_blank"]');
        const isCard = cls.includes('ad') || cls.includes('pr') || cls.includes('sponsor')
          || container.tagName === 'ARTICLE' || container.tagName === 'SECTION'
          || (hasExtLink && container.getBoundingClientRect().height < window.innerHeight * 1.15);
        if (isCard && container.children.length <= 12) {
          hideElement(container);
          break;
        }
        container = container.parentElement;
      }
    }

    // 4) Hide suspicious fixed/sticky overlay ad bars (targeted query avoids layout thrashing)
    const allEls = root.querySelectorAll('div[style*="fixed"], div[style*="sticky"], aside, div[class*="fixed"], div[class*="sticky"]');
    for (let i = 0; i < allEls.length; i++) {
      const el = allEls[i];
      if (el.dataset && el.dataset.__twixiveChecked) continue;
      if (el.dataset) el.dataset.__twixiveChecked = '1';
      if (hasVideoInside(el)) continue;
      const a = el.querySelector('a[href]');
      if (a) {
        const host = getHost(a.href);
        if (isAdUrl(a.href) || (a.target === '_blank' && host && !isSafeHost(host))) {
          hideElement(el);
        }
      }
    }

    // 5) Smart preloading + offscreen decoder release + gentle expo-out settle + dual-persisted hide watched videos
    if (!window.__txWatchedInit) {
      window.__txWatchedInit = true;
      window.__txWatchedKey = '__tx_watched_ids_v1';
      window.__txWatchedMax = 3000;
      window.__txWatchedSession = new Set();
      window.__txWatchedTimers = new WeakMap();
      window.__txSkippedKeys = new Set();
      window.__txSkippedCount = 0;
      window.__txLastSkipAt = 0;
      window.__txConsecutiveSkips = 0;

      let lsArr = [];
      try {
        const raw = localStorage.getItem(window.__txWatchedKey);
        const parsed = raw ? JSON.parse(raw) : [];
        if (Array.isArray(parsed)) lsArr = parsed;
      } catch (e) {}

      let nativeArr = [];
      try {
        if (window.TxWatched && window.TxWatched.getAllJson) {
          const nRaw = window.TxWatched.getAllJson();
          const nParsed = nRaw ? JSON.parse(nRaw) : [];
          if (Array.isArray(nParsed)) nativeArr = nParsed;
          if (lsArr.length > 0 && window.TxWatched.mergeJson) {
            window.TxWatched.mergeJson(JSON.stringify(lsArr));
          }
        }
      } catch (e) {}

      const merged = nativeArr.concat(lsArr).slice(-window.__txWatchedMax);
      window.__txWatchedSet = new Set(merged);
      window.__txWatchedOrder = Array.from(window.__txWatchedSet);

      window.__txSaveWatched = function (primaryKey, addedKeys, allKeys) {
        try {
          if (window.TxWatched) {
            if (window.TxWatched.markVideo && primaryKey) {
              window.TxWatched.markVideo(primaryKey, JSON.stringify(allKeys || addedKeys || []));
            } else if (addedKeys && addedKeys.length && window.TxWatched.mergeJson) {
              window.TxWatched.mergeJson(JSON.stringify(addedKeys));
            } else if (addedKeys && addedKeys.length && window.TxWatched.addKey) {
              for (let i = 0; i < addedKeys.length; i++) {
                window.TxWatched.addKey(addedKeys[i]);
              }
            }
          }
          if (window.__txWatchedOrder.length > window.__txWatchedMax) {
            window.__txWatchedOrder = window.__txWatchedOrder.slice(-window.__txWatchedMax);
          }
          localStorage.setItem(window.__txWatchedKey, JSON.stringify(window.__txWatchedOrder));
        } catch (e) {}
      };
      window.__txGetWatchedCount = function () {
        if (window.TxWatched && window.TxWatched.getCount) {
          try { return window.TxWatched.getCount(); } catch (e) {}
        }
        return window.__txWatchedSet ? window.__txWatchedSet.size : 0;
      };
      window.__txGetSkippedCount = function () {
        return window.__txSkippedCount || 0;
      };
      window.__txSanitizeReelsState = function (forceClear) {
        if (window.__txHideWatched === false) return;
        try {
          if (forceClear) {
            localStorage.removeItem('twixive_reels_state');
            return;
          }
          const raw = localStorage.getItem('twixive_reels_state');
          if (!raw) return;
          const parsed = JSON.parse(raw);
          const data = parsed && parsed.data ? parsed.data : parsed;
          if (!data || typeof data !== 'object') return;
          const mode = data.mode === 'trend' ? 'trend' : 'ranking';
          const bucket = data[mode];
          if (!bucket || !Array.isArray(bucket.history) || bucket.history.length === 0) return;
          const ptr = typeof bucket.pointer === 'number' ? bucket.pointer : (bucket.history.length - 1);
          const cur = bucket.history[Math.max(0, Math.min(ptr, bucket.history.length - 1))];
          const vid = (cur && typeof cur === 'object' && cur.videoId) ? String(cur.videoId).toLowerCase() : '';
          if (vid && window.__txWatchedSet && (
              window.__txWatchedSet.has('reels:' + vid) ||
              window.__txWatchedSet.has('id:' + vid) ||
              window.__txWatchedSet.has('tweet:' + vid))) {
            localStorage.removeItem('twixive_reels_state');
          }
        } catch (e) {}
      };
      window.__txClearWatched = function () {
        window.__txWatchedOrder = [];
        window.__txWatchedSet = new Set();
        window.__txWatchedSession = new Set();
        window.__txSkippedKeys = new Set();
        window.__txSkippedCount = 0;
        window.__txConsecutiveSkips = 0;
        try { localStorage.removeItem(window.__txWatchedKey); } catch (e) {}
        try { localStorage.removeItem('twixive_reels_state'); } catch (e) {}
        try { if (window.TxWatched && window.TxWatched.clearAll) window.TxWatched.clearAll(); } catch (e) {}
      };

      // Sanitize TwiXive's 5-minute reels state cache so watched videos never get pinned on reopen
      window.__txSanitizeReelsState(false);

      // Resume state (used when returning from background or when hide-watched is OFF)
      window.__txResumeKey = '__tx_resume_state_v1';
      window.__txResumeTarget = null;
      window.__txResumeTargetKeys = new Set();
      window.__txActiveReelsId = '';
      window.__txActiveReelsShownAt = 0;
      window.__txActiveReelsKeys = null;
      try {
        let rRaw = '';
        if (window.TxWatched && window.TxWatched.getResumeStateJson) {
          rRaw = window.TxWatched.getResumeStateJson() || '';
        }
        if (!rRaw) {
          rRaw = localStorage.getItem(window.__txResumeKey) || '';
        }
        if (rRaw) {
          const rParsed = JSON.parse(rRaw);
          if (rParsed && typeof rParsed === 'object' && Array.isArray(rParsed.keys) && rParsed.keys.length > 0) {
            window.__txResumeTarget = rParsed;
            for (let i = 0; i < rParsed.keys.length; i++) {
              window.__txResumeTargetKeys.add(rParsed.keys[i]);
              // Only exempt resume target from hiding when hideWatched is explicitly OFF
              if (window.__txHideWatched === false) {
                window.__txWatchedSession.add(rParsed.keys[i]);
              }
            }
          }
        }
      } catch (e) {}
    }

    function getVideoKeys(v) {
      const keys = [];
      if (!v) return keys;
      function push(k) {
        if (!k) return;
        const norm = String(k).trim().toLowerCase();
        if (norm && keys.indexOf(norm) === -1) keys.push(norm);
      }

      // 0) TwiXive native Reels ID (exact match for data.twixive.net video.id!)
      const reelsId = v.getAttribute && v.getAttribute('data-reels-id');
      if (reelsId && reelsId.trim().length >= 4) {
        push('reels:' + reelsId.trim());
      }

      // 1) Nearest X/Twitter /status/<id> link or data-*-id (most stable across sessions)
      let p = v;
      for (let d = 0; d < 7 && p && p !== document.body; d++) {
        if (p.querySelectorAll) {
          const a = p.querySelector('a[href*="/status/"]');
          if (a && a.href) {
            const m = a.href.match(/\/status\/(\d{10,25})/);
            if (m) push('tweet:' + m[1]);
          }
        }
        if (p.getAttribute) {
          const did = p.getAttribute('data-reels-id') || p.getAttribute('data-tweet-id')
            || p.getAttribute('data-post-id') || p.getAttribute('data-video-id')
            || p.getAttribute('data-item-id');
          if (did && did.trim().length >= 4) {
            if (p.getAttribute('data-reels-id')) push('reels:' + did.trim());
            else push('id:' + did.trim());
          }
        }
        p = p.parentElement;
        if (p && p.querySelectorAll && p.querySelectorAll('video').length > 1) break;
      }

      // 2) Stable poster thumbnail media ID (works even when video.src is blob:)
      const poster = v.poster || (v.getAttribute && v.getAttribute('poster')) || '';
      if (poster && poster.indexOf('https://') === 0) {
        const pm = poster.match(/(?:amplify_video_thumb|ext_tw_video_thumb|tweet_video_thumb)\/(\d{8,25})/);
        if (pm) push('media:' + pm[1]);
        const pq = poster.indexOf('?');
        push('poster:' + (pq >= 0 ? poster.substring(0, pq) : poster));
      }

      // 3) Direct https:// video URL stripped of query params
      let src = v.currentSrc || v.src || '';
      if (!src) {
        const s = v.querySelector && v.querySelector('source');
        if (s) src = s.src || s.getAttribute('src') || '';
      }
      if (src && src.indexOf('https://') === 0) {
        const q = src.indexOf('?');
        push(q >= 0 ? src.substring(0, q) : src);
      }
      return keys;
    }

    function getPrimaryKey(keys) {
      return (keys && keys.length > 0) ? keys[0] : '';
    }

    function isProtectedRoot(el) {
      if (!el) return true;
      const tag = el.tagName ? el.tagName.toUpperCase() : '';
      if (tag === 'BODY' || tag === 'HTML' || tag === 'MAIN' || tag === 'HEADER' || tag === 'NAV') return true;
      const id = (el.id || '').toLowerCase();
      if (id === '__next' || id === 'root' || id === 'app' || id === 'main') return true;
      if (el.querySelector && el.querySelector('nav, header, [role="navigation"]')) return true;
      return false;
    }

    function findSingleVideoCard(v) {
      let bestCard = null;
      let p = v.parentElement;
      for (let d = 0; d < 7 && p; d++) {
        if (isProtectedRoot(p)) break;
        const vidCount = p.querySelectorAll ? p.querySelectorAll('video').length : 0;
        if (vidCount !== 1) break;
        const tag = p.tagName ? p.tagName.toUpperCase() : '';
        const cls = (typeof p.className === 'string' ? p.className : '').toLowerCase();
        const stAttr = (p.getAttribute && p.getAttribute('style') || '').toLowerCase();
        const isExplicitCard = tag === 'ARTICLE' || tag === 'LI'
            || cls.indexOf('snap-start') !== -1 || cls.indexOf('snap-center') !== -1
            || cls.indexOf('swiper-slide') !== -1
            || cls.indexOf('h-screen') !== -1 || cls.indexOf('h-dvh') !== -1
            || cls.indexOf('100dvh') !== -1 || cls.indexOf('100vh') !== -1
            || cls.indexOf('min-h-screen') !== -1
            || cls.indexOf('reel-item') !== -1 || cls.indexOf('reel-card') !== -1
            || cls.indexOf('video-card') !== -1 || cls.indexOf('video-item') !== -1
            || stAttr.indexOf('scroll-snap-align') !== -1
            || (p.hasAttribute && p.hasAttribute('data-index'));
        if (isExplicitCard) {
          bestCard = p;
          // Prefer outer slide container if still single-video and not protected
          const parent = p.parentElement;
          if (!parent || isProtectedRoot(parent)
              || (parent.querySelectorAll && parent.querySelectorAll('video').length !== 1)) {
            break;
          }
        }
        p = p.parentElement;
      }
      return bestCard;
    }

    function findScrollContainer(el) {
      let p = el ? el.parentElement : null;
      while (p && p !== document.body && p !== document.documentElement) {
        const st = window.getComputedStyle ? window.getComputedStyle(p) : null;
        if (st && (st.overflowY === 'auto' || st.overflowY === 'scroll') && p.scrollHeight > p.clientHeight + 40) {
          return p;
        }
        p = p.parentElement;
      }
      return document.scrollingElement || document.documentElement || document.body;
    }

    function autoSkipCurrentVideo(v, key) {
      const now = Date.now();
      if (now - window.__txLastSkipAt < 280) return;
      if (window.__txConsecutiveSkips >= 15) return;
      window.__txLastSkipAt = now;
      window.__txConsecutiveSkips++;

      if (!window.__txSkippedKeys.has(key)) {
        window.__txSkippedKeys.add(key);
        window.__txSkippedCount++;
      }

      try { v.pause(); } catch (e) {}

      // Try clicking an explicit next-reel button if present
      const nextBtn = document.querySelector(
        'button[aria-label*="next" i], button[aria-label*="次"], button[title*="next" i]'
      );
      if (nextBtn) {
        try { nextBtn.click(); return; } catch (e) {}
      }

      // Otherwise scroll down by one viewport height on the scroll container
      const scroller = findScrollContainer(v);
      const step = (scroller && scroller.clientHeight > 200) ? scroller.clientHeight : (window.innerHeight || 700);
      try {
        scroller.scrollBy({ top: step, behavior: 'auto' });
      } catch (e) {
        try { window.scrollBy(0, step); } catch (e2) {}
      }
    }

    function hideWatchedCard(v, key) {
      if (!v) return false;
      // On TwiXive /reels Framer Motion deck, FeedFilter already removes watched items at the
      // network JSON layer; never try to hide or scroll-skip the active React deck video.
      if (v.hasAttribute && v.hasAttribute('data-reels-id')) {
        return false;
      }
      if (v.dataset && v.dataset.__txHiddenKey === key) return true;
      const target = findSingleVideoCard(v);
      // If we can't safely isolate a feed card (e.g. single-video virtualized shell),
      // auto-skip to the next item instead of blanking out #__next!
      if (!target) {
        autoSkipCurrentVideo(v, key);
        return true;
      }
      if (v.dataset) v.dataset.__txHiddenKey = key;
      try { v.pause(); } catch (e) {}
      hideElement(target);
      try { target.style.setProperty('min-height', '0', 'important'); } catch (e) {}
      try { target.style.setProperty('max-height', '0', 'important'); } catch (e) {}
      try { target.style.setProperty('margin', '0', 'important'); } catch (e) {}
      try { target.style.setProperty('padding', '0', 'important'); } catch (e) {}
      try { target.style.setProperty('overflow', 'hidden', 'important'); } catch (e) {}
      if (!window.__txSkippedKeys.has(key)) {
        window.__txSkippedKeys.add(key);
        window.__txSkippedCount++;
      }
      return true;
    }

    function unhideCardIfReused(v, currentKey) {
      if (!v || !v.dataset || !v.dataset.__txHiddenKey) return;
      if (v.dataset.__txHiddenKey === currentKey) return;
      delete v.dataset.__txHiddenKey;
      const target = findSingleVideoCard(v);
      if (!target) return;
      ['display', 'visibility', 'height', 'min-height', 'max-height', 'margin', 'padding', 'overflow', 'pointer-events']
        .forEach(function (prop) {
          try { target.style.removeProperty(prop); } catch (e) {}
        });
    }

    function checkAndHandleWatched(v) {
      if (!v || window.__txHideWatched === false) return false;
      const keys = getVideoKeys(v);
      if (keys.length === 0) return false;
      const primaryKey = getPrimaryKey(keys);

      if (v.dataset && v.dataset.__txHiddenKey && keys.indexOf(v.dataset.__txHiddenKey) === -1) {
        unhideCardIfReused(v, primaryKey);
      }

      // Skip if any key was just recorded during THIS session
      for (let i = 0; i < keys.length; i++) {
        if (window.__txWatchedSession && window.__txWatchedSession.has(keys[i])) {
          window.__txConsecutiveSkips = 0;
          return false;
        }
      }

      // Hide/skip if ANY candidate key matches a previously watched video
      for (let i = 0; i < keys.length; i++) {
        if (window.__txWatchedSet && window.__txWatchedSet.has(keys[i])) {
          return hideWatchedCard(v, keys[i]);
        }
      }

      window.__txConsecutiveSkips = 0;
      return false;
    }

    function markKeysWatched(keys) {
      if (!keys || keys.length === 0) return;
      const primaryKey = getPrimaryKey(keys);
      const newlyAdded = [];
      for (let i = 0; i < keys.length; i++) {
        const k = keys[i];
        window.__txWatchedSession.add(k);
        if (!window.__txWatchedSet.has(k)) {
          window.__txWatchedSet.add(k);
          window.__txWatchedOrder.push(k);
          newlyAdded.push(k);
        }
      }
      if (newlyAdded.length > 0) {
        window.__txSaveWatched(primaryKey, newlyAdded, keys);
      }
    }

    function markVideoWatched(v) {
      if (!v) return;
      markKeysWatched(getVideoKeys(v));
    }

    function trackActiveReelsVideo(v) {
      if (!v || !v.hasAttribute || !v.hasAttribute('data-reels-id')) return;
      const rid = (v.getAttribute('data-reels-id') || '').trim();
      if (!rid) return;
      const now = Date.now();
      if (window.__txActiveReelsId && window.__txActiveReelsId !== rid) {
        // User swiped from previous Reel to a new Reel — immediately record previous Reel!
        if (window.__txActiveReelsKeys && (now - window.__txActiveReelsShownAt >= 200)) {
          markKeysWatched(window.__txActiveReelsKeys);
        }
      }
      if (window.__txActiveReelsId !== rid) {
        window.__txActiveReelsId = rid;
        window.__txActiveReelsShownAt = now;
        window.__txActiveReelsKeys = getVideoKeys(v);
      } else if (!window.__txActiveReelsKeys || window.__txActiveReelsKeys.length < 2) {
        window.__txActiveReelsKeys = getVideoKeys(v);
      }
    }

    // Bind capture-phase media listeners once for instant hiding and reliable watched recording
    if (!window.__txWatchedEventBound) {
      window.__txWatchedEventBound = true;
      const onMediaEvent = function (e) {
        const el = e.target;
        if (!el || el.tagName !== 'VIDEO') return;
        trackActiveReelsVideo(el);
        if (checkAndHandleWatched(el)) return;
        const isReelsDeck = el.hasAttribute && el.hasAttribute('data-reels-id');
        const delayMs = isReelsDeck ? 600 : 900;
        if (e.type === 'play' || e.type === 'playing' || (isReelsDeck && e.type === 'loadedmetadata')) {
          if (window.__txWatchedTimers && !window.__txWatchedTimers.has(el)) {
            const t = setTimeout(function () {
              if (window.__txWatchedTimers) window.__txWatchedTimers.delete(el);
              if (isReelsDeck || !el.paused) {
                markVideoWatched(el);
              }
            }, delayMs);
            window.__txWatchedTimers.set(el, t);
          }
        }
      };
      document.addEventListener('loadedmetadata', onMediaEvent, true);
      document.addEventListener('canplay', onMediaEvent, true);
      document.addEventListener('play', onMediaEvent, true);
      document.addEventListener('playing', onMediaEvent, true);
    }

    const videos = root.querySelectorAll('video');
    function manageVideoPreload(activeVideo) {
      const list = document.querySelectorAll('video');
      let activeIdx = -1;
      for (let i = 0; i < list.length; i++) {
        if (list[i] === activeVideo) {
          activeIdx = i;
          break;
        }
      }
      if (activeIdx === -1) return;

      for (let j = 0; j < list.length; j++) {
        const v = list[j];
        if (j === activeIdx) {
          if (v.preload !== 'auto') v.preload = 'auto';
        } else if (j === activeIdx + 1) {
          if (v.preload !== 'auto') {
            v.preload = 'auto';
            if (v.readyState === 0 && (v.currentSrc || v.src) && !(v.dataset && v.dataset.__txPreloaded)) {
              if (v.dataset) v.dataset.__txPreloaded = '1';
              try { v.load(); } catch (e) {}
            }
          }
        } else if (j === activeIdx + 2 || j === activeIdx - 1) {
          if (v.preload !== 'metadata') v.preload = 'metadata';
          if (!v.paused && j !== activeIdx) {
            try { v.pause(); } catch (e) {}
          }
        } else {
          if (!v.paused) {
            try { v.pause(); } catch (e) {}
          }
          if (v.preload === 'auto') v.preload = 'none';
        }
      }
    }

    if (videos.length > 0 && !window.__txVideoIO && 'IntersectionObserver' in window) {
      window.__txVideoIO = new IntersectionObserver(function (entries) {
        for (let i = 0; i < entries.length; i++) {
          const entry = entries[i];
          const v = entry.target;
          if (entry.isIntersecting && entry.intersectionRatio >= 0.45) {
            trackActiveReelsVideo(v);
            if (checkAndHandleWatched(v)) continue;
            v.classList.remove('__tx-entering');
            v.classList.add('__tx-settled');
            manageVideoPreload(v);
            const isReelsDeck = v.hasAttribute && v.hasAttribute('data-reels-id');
            if ((isReelsDeck || !v.paused) && window.__txWatchedTimers && !window.__txWatchedTimers.has(v)) {
              const t = setTimeout(function () {
                if (window.__txWatchedTimers) window.__txWatchedTimers.delete(v);
                if (isReelsDeck || !v.paused) {
                  markVideoWatched(v);
                }
              }, isReelsDeck ? 600 : 1000);
              window.__txWatchedTimers.set(v, t);
            }
          } else if (!entry.isIntersecting) {
            if (window.__txWatchedTimers && window.__txWatchedTimers.has(v)) {
              clearTimeout(window.__txWatchedTimers.get(v));
              window.__txWatchedTimers.delete(v);
            }
            v.classList.remove('__tx-settled');
            v.classList.add('__tx-entering');
          }
        }
      }, { threshold: [0, 0.45] });
    }
    for (let i = 0; i < videos.length; i++) {
      const v = videos[i];
      if (!v.hasAttribute('playsinline')) {
        v.setAttribute('playsinline', '');
        v.setAttribute('webkit-playsinline', '');
      }
      trackActiveReelsVideo(v);
      if (checkAndHandleWatched(v)) continue;
      if (!v.dataset || v.dataset.__txFadeBound) continue;
      v.dataset.__txFadeBound = '1';
      v.classList.add('__tx-settled');
      if (window.__txVideoIO) {
        window.__txVideoIO.observe(v);
      }
      if (v.hasAttribute && v.hasAttribute('data-reels-id') && window.__txWatchedTimers && !window.__txWatchedTimers.has(v)) {
        const t = setTimeout(function () {
          if (window.__txWatchedTimers) window.__txWatchedTimers.delete(v);
          markVideoWatched(v);
        }, 600);
        window.__txWatchedTimers.set(v, t);
      }
      if (i === 1 && v.preload !== 'auto') {
        v.preload = 'auto';
      }
    }

    // 6) Background resume + reliable pause flush so watched videos never reappear on restart
    if (!window.__txResumeInit) {
      window.__txResumeInit = true;
      window.__txResumeDone = false;
      window.__txResumeLastSave = 0;

      window.__txFindActiveVideo = function () {
        const reelsV = document.querySelector('video[data-reels-id]');
        if (reelsV) return reelsV;
        const list = document.querySelectorAll('video');
        if (!list.length) return null;
        let best = null;
        let bestScore = -1;
        const vh = window.innerHeight || 700;
        for (let i = 0; i < list.length; i++) {
          const v = list[i];
          const r = v.getBoundingClientRect();
          const visH = Math.max(0, Math.min(r.bottom, vh) - Math.max(r.top, 0));
          const score = (!v.paused ? 1000 : 0) + visH;
          if (score > bestScore && visH > 40) {
            bestScore = score;
            best = v;
          }
        }
        return best || list[0];
      };

      window.__txSaveResumeNow = function (forceVideo) {
        if (window.__txResumeEnabled === false) return;
        const v = forceVideo || window.__txFindActiveVideo();
        if (!v) return;
        const keys = getVideoKeys(v);
        if (!keys || keys.length === 0) return;
        const scroller = findScrollContainer(v);
        const state = {
          url: location.href,
          keys: keys,
          time: (typeof v.currentTime === 'number' && isFinite(v.currentTime)) ? v.currentTime : 0,
          scrollY: scroller ? (scroller.scrollTop || 0) : (window.scrollY || 0),
          savedAt: Date.now()
        };
        const json = JSON.stringify(state);
        try { localStorage.setItem(window.__txResumeKey, json); } catch (e) {}
        try {
          if (window.TxWatched && window.TxWatched.saveResumeState) {
            window.TxWatched.saveResumeState(json);
          }
        } catch (e) {}
      };

      window.__txOnAppPause = function () {
        const v = window.__txFindActiveVideo();
        if (v) {
          // Immediately mark the currently watched video so reopening the app skips it
          if (window.__txHideWatched !== false) {
            markVideoWatched(v);
          }
          window.__txSaveResumeNow(v);
        } else if (window.__txActiveReelsKeys && window.__txHideWatched !== false) {
          markKeysWatched(window.__txActiveReelsKeys);
        }
        if (window.__txSanitizeReelsState) {
          window.__txSanitizeReelsState(true);
        }
      };

      window.__txResumeActiveVideo = function () {
        if (window.__txResumeEnabled === false) return;
        const v = window.__txFindActiveVideo();
        if (!v) return;
        try {
          if (v.paused) {
            const p = v.play();
            if (p && typeof p.catch === 'function') p.catch(function () {});
          }
        } catch (e) {}
      };

      window.__txTryRestoreResume = function () {
        // When hide-watched is enabled, cold starts advance directly to fresh unwatched videos
        if (window.__txHideWatched !== false) return false;
        if (window.__txResumeEnabled === false || window.__txResumeDone || !window.__txResumeTarget) return false;
        const target = window.__txResumeTarget;
        const list = document.querySelectorAll('video');
        for (let i = 0; i < list.length; i++) {
          const v = list[i];
          const keys = getVideoKeys(v);
          let matched = false;
          for (let k = 0; k < keys.length; k++) {
            if (window.__txResumeTargetKeys.has(keys[k])) {
              matched = true;
              break;
            }
          }
          if (matched) {
            window.__txResumeDone = true;
            try { v.scrollIntoView({ block: 'center', behavior: 'auto' }); } catch (e) {}
            const seekTo = target.time || 0;
            const applySeekAndPlay = function () {
              try {
                if (seekTo > 1 && (!v.duration || seekTo < v.duration - 1)) {
                  v.currentTime = seekTo;
                }
              } catch (e) {}
              try {
                const p = v.play();
                if (p && typeof p.catch === 'function') p.catch(function () {});
              } catch (e) {}
            };
            if (v.readyState >= 1) {
              applySeekAndPlay();
            } else {
              v.addEventListener('loadedmetadata', applySeekAndPlay, { once: true });
            }
            return true;
          }
        }
        return false;
      };

      document.addEventListener('timeupdate', function (e) {
        if (window.__txResumeEnabled === false) return;
        const el = e.target;
        if (!el || el.tagName !== 'VIDEO' || el.paused) return;
        const now = Date.now();
        if (now - window.__txResumeLastSave < 1500) return;
        window.__txResumeLastSave = now;
        window.__txSaveResumeNow(el);
      }, true);

      document.addEventListener('visibilitychange', function () {
        if (document.hidden) {
          window.__txOnAppPause();
        } else {
          window.__txResumeActiveVideo();
        }
      });

      window.addEventListener('pagehide', function () {
        window.__txOnAppPause();
      });
    }

    if (window.__txTryRestoreResume) {
      window.__txTryRestoreResume();
    }
  }

  // Block click hijacks on ad / unknown external URLs at capture phase
  document.addEventListener('click', function (e) {
    let el = e.target;
    while (el && el !== document) {
      if (el.tagName === 'A' && el.href) {
        if (isAdUrl(el.href)) {
          e.preventDefault();
          e.stopPropagation();
          hideElement(el);
          return false;
        }
      }
      el = el.parentElement;
    }
  }, true);

  // Preconnect to X/Twitter video CDN so first Reel starts faster
  function injectPreconnects() {
    if (document.getElementById('__twixive_preconnect') || !document.head) return;
    const marker = document.createElement('meta');
    marker.id = '__twixive_preconnect';
    document.head.appendChild(marker);
    ['https://video.twimg.com', 'https://pbs.twimg.com'].forEach(function (origin) {
      const link = document.createElement('link');
      link.rel = 'preconnect';
      link.href = origin;
      link.crossOrigin = '';
      document.head.appendChild(link);
    });
  }

  injectStyle();
  injectPreconnects();
  cleanNode(document);

  let timer = null;
  const observer = new MutationObserver(function () {
    if (timer || document.hidden) return;
    timer = setTimeout(function () {
      timer = null;
      if (document.hidden) return;
      injectStyle();
      cleanNode(document);
    }, 350);
  });

  if (document.documentElement) {
    observer.observe(document.documentElement, {
      childList: true,
      subtree: true
    });
  }

  // Lightweight periodic sweep for lazy-injected reels ads (paused in background)
  setInterval(function () {
    if (document.hidden) return;
    injectStyle();
    injectPreconnects();
    cleanNode(document);
  }, 3000);
})();
