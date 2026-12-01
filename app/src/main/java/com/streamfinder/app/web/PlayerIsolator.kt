package com.streamfinder.app.web

/**
 * JS, který na stránce bombuje najde přehrávač (iframe/video + seznam serverů),
 * schová všechno ostatní a přizpůsobí viewport, aby přehrávač vyplnil displej.
 *
 * Hledání běží opakovaně ~25 s, protože přehrávač se dotahuje AJAXem
 * (prehravace_ajax.php → player.php) až po načtení stránky. Nově přidané
 * prvky (reklamní překryvy apod.) se při každém průchodu znovu schovají.
 */
object PlayerIsolator {

    val ISOLATE_JS = """
        (function() {
          if (window.__kineckoIsolate) return;
          window.__kineckoIsolate = true;

          var SERVER_RE = /^(voe2?\.sx|voe\.sx|streamtape\.com|mixdrop\.(co|ag|club)|byse\.sx|doodstream|dood\.|filemoon|vidoza|upstream|streamlare|netu)/i;
          var target = null, started = Date.now(), fitted = false;

          function area(el) { var r = el.getBoundingClientRect(); return r.width * r.height; }

          function findServerList() {
            var els = document.querySelectorAll('a, li, button, div, span');
            for (var i = 0; i < els.length; i++) {
              var el = els[i];
              if (el.children.length > 2) continue;
              if (SERVER_RE.test((el.textContent || '').trim())) return el;
            }
            return null;
          }

          function findMedia() {
            var best = null, bestArea = 40000; // min. cca 250x160 px, ať nechytíme malé reklamní iframy
            var els = document.querySelectorAll('iframe, video');
            for (var i = 0; i < els.length; i++) {
              var a = area(els[i]);
              if (a > bestArea) { bestArea = a; best = els[i]; }
            }
            return best;
          }

          function findTarget() {
            var media = findMedia(), list = findServerList();
            if (media && list) {
              var a = media;
              while (a && !a.contains(list)) a = a.parentElement;
              if (a && a !== document.body && a !== document.documentElement) return a;
            }
            // Seznam serverů zatím není (nebo je jinde) – po pár sekundách vezmeme aspoň přehrávač.
            if (media && Date.now() - started > 5000) return media.parentElement;
            return null;
          }

          function hide(el) {
            if (el.tagName === 'SCRIPT' || el.tagName === 'STYLE' || el.tagName === 'LINK') return;
            el.style.setProperty('display', 'none', 'important');
          }

          function isolate() {
            var el = target;
            while (el && el !== document.body && el !== document.documentElement) {
              var parent = el.parentElement;
              if (!parent) break;
              for (var c = parent.firstElementChild; c; c = c.nextElementSibling) {
                if (c !== el) hide(c);
              }
              if (el !== target) {
                el.style.setProperty('margin', '0', 'important');
                el.style.setProperty('padding', '0', 'important');
                el.style.setProperty('width', 'auto', 'important');
                el.style.setProperty('max-width', 'none', 'important');
                el.style.setProperty('min-height', '0', 'important');
                el.style.setProperty('background', '#000', 'important');
                el.style.setProperty('border', '0', 'important');
              }
              el = parent;
            }
            var root = document.documentElement, body = document.body;
            [root, body].forEach(function(e) {
              e.style.setProperty('background', '#000', 'important');
              e.style.setProperty('margin', '0', 'important');
              e.style.setProperty('padding', '0', 'important');
              e.style.setProperty('overflow-x', 'hidden', 'important');
            });
            body.style.setProperty('display', 'flex', 'important');
            body.style.setProperty('flex-direction', 'column', 'important');
            body.style.setProperty('justify-content', 'center', 'important');
            body.style.setProperty('min-height', '100vh', 'important');
            target.style.setProperty('margin', '0 auto', 'important');

            if (!fitted) {
              fitted = true;
              var w = Math.ceil(target.getBoundingClientRect().width) || target.scrollWidth;
              if (w > 0) {
                var meta = document.querySelector('meta[name=viewport]');
                if (!meta) { meta = document.createElement('meta'); meta.name = 'viewport'; document.head.appendChild(meta); }
                meta.setAttribute('content', 'width=' + w + ', user-scalable=yes');
              }
              window.scrollTo(0, 0);
            }
          }

          function tick() {
            if (!target || !document.contains(target)) { target = findTarget(); fitted = false; }
            if (target) isolate();
          }

          tick();
          var timer = setInterval(function() {
            tick();
            if (Date.now() - started > 25000) clearInterval(timer);
          }, 400);
        })();
    """.trimIndent()
}
