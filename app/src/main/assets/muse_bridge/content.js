const isMakeFun = window.location.hostname.includes('make.fun');
let port = null;
let reconnectTimer = null;
let lastSentAvatarSrc = '';

function connectPort() {
  if (port) return;
  try {
    const p = browser.runtime.connectNative("muse_bridge");
    port = p;
    p.onMessage.addListener(handleNativeMessage);
    p.onDisconnect.addListener(() => {
      if (port === p) port = null;
      scheduleReconnect();
    });
  } catch (_) {
    port = null;
    scheduleReconnect();
  }
}

function scheduleReconnect() {
  if (reconnectTimer) return;
  reconnectTimer = setTimeout(() => {
    reconnectTimer = null;
    connectPort();
  }, 1500);
}

function safePostMessage(payload) {
  if (!port) connectPort();
  try {
    if (port) port.postMessage(payload);
  } catch (_) {
    port = null;
    scheduleReconnect();
  }
}

function findChatInput() {
  const candidates = [
    ...document.querySelectorAll('textarea'),
    ...document.querySelectorAll('[contenteditable="true"]'),
    ...document.querySelectorAll('input[type="text"]')
  ];
  return candidates.find(el => {
    const ph = (el.getAttribute('placeholder') || '').toLowerCase();
    if (ph.includes('search') || ph.includes('cari')) return false;
    if (el.disabled) return false;
    const style = window.getComputedStyle(el);
    if (style.display === 'none' || style.visibility === 'hidden') return false;
    const rect = el.getBoundingClientRect();
    return (rect.width > 40 && rect.height > 12) || ph.includes('pesan') || ph.includes('message');
  });
}

function getInputText(el) {
  if (!el) return '';
  if (el.tagName === 'TEXTAREA' || el.tagName === 'INPUT') return (el.value || '').trim();
  return (el.innerText || el.textContent || '').trim();
}

function setInputText(el, text) {
  el.focus();
  if (el.tagName === 'TEXTAREA' || el.tagName === 'INPUT') {
    const proto = el.tagName === 'TEXTAREA'
      ? window.HTMLTextAreaElement.prototype
      : window.HTMLInputElement.prototype;
    const setter = Object.getOwnPropertyDescriptor(proto, 'value')?.set;
    if (setter) setter.call(el, text);
    else el.value = text;
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  } else {
    el.textContent = text;
    try {
      el.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: text }));
    } catch (_) {
      el.dispatchEvent(new Event('input', { bubbles: true }));
    }
  }
}

function clickSendButtonNear(el) {
  const container = el.closest('form') || el.parentElement?.parentElement?.parentElement || document.body;
  const buttons = [...container.querySelectorAll('button:not([disabled])')];
  const sendBtn = buttons.reverse().find(b => {
    const label = `${b.getAttribute('aria-label') || ''} ${b.getAttribute('title') || ''} ${b.innerText || ''}`.toLowerCase();
    if (/(attach|upload|plus|add|mic|voice|record|call|menu|close|cancel)/i.test(label)) return false;
    return true;
  });
  if (sendBtn) {
    sendBtn.click();
    return true;
  }
  return false;
}

function triggerSend(el) {
  el.focus();
  el.dispatchEvent(new KeyboardEvent('keydown', {
    key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true
  }));
  el.dispatchEvent(new KeyboardEvent('keyup', {
    key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true
  }));

  setTimeout(() => {
    if (getInputText(el).length > 0) {
      clickSendButtonNear(el);
    }
  }, 180);

  setTimeout(() => {
    if (getInputText(el).length > 0) {
      el.dispatchEvent(new Event('input', { bubbles: true }));
      clickSendButtonNear(el);
    }
  }, 600);
}

async function fetchAsBase64(url, maxBytes = 2 * 1024 * 1024) {
  try {
    const resp = await fetch(url);
    if (!resp.ok) return null;
    const blob = await resp.blob();
    if (blob.size > maxBytes) return null;
    return await new Promise((resolve) => {
      const reader = new FileReader();
      reader.onloadend = () => {
        const res = typeof reader.result === 'string' ? reader.result : '';
        const base64 = res.includes(',') ? res.split(',')[1] : '';
        resolve({ base64, mime: blob.type || '' });
      };
      reader.onerror = () => resolve(null);
      reader.readAsDataURL(blob);
    });
  } catch (_) {
    return null;
  }
}

function imageToBase64ViaCanvas(imgEl) {
  try {
    const canvas = document.createElement('canvas');
    canvas.width = imgEl.naturalWidth;
    canvas.height = imgEl.naturalHeight;
    const ctx = canvas.getContext('2d');
    ctx.drawImage(imgEl, 0, 0);
    const dataUrl = canvas.toDataURL('image/png');
    return { base64: dataUrl.split(',')[1], mime: 'image/png' };
  } catch (_) {
    return null;
  }
}

function findMuseAvatarElement(museName) {
  const nameLower = (museName || '').toLowerCase();
  const imgs = [...document.querySelectorAll('img')];
  let bestEl = null;
  let bestScore = 0;

  for (const img of imgs) {
    const src = (img.currentSrc || img.src || '').trim();
    if (!src || src.startsWith('data:image/svg') || src.endsWith('.svg')) continue;

    const rect = img.getBoundingClientRect();
    const w = rect.width || img.naturalWidth || 0;
    const h = rect.height || img.naturalHeight || 0;
    if (w < 28 || h < 28 || w > 160 || h > 160) continue;

    const ratio = w / h;
    if (ratio < 0.75 || ratio > 1.35) continue;

    const meta = `${img.alt || ''} ${img.className || ''} ${img.parentElement?.className || ''} ${src}`.toLowerCase();
    if (/(favicon|logo|google|calendar|icon|badge|emoji|check|menu|tool|app)/i.test(meta)) continue;

    let score = 0;
    if (nameLower && meta.includes(nameLower)) score += 10;
    if (/(avatar|profile|character|agent|muse|portrait)/i.test(meta)) score += 6;

    const style = window.getComputedStyle(img);
    const br = parseFloat(style.borderRadius || '0');
    if (style.borderRadius?.includes('%') || br >= 14) score += 3;
    if (rect.top >= 0 && rect.top <= 240) score += 2;

    if (score >= 5 && score > bestScore) {
      bestScore = score;
      bestEl = img;
    }
  }
  return bestEl;
}

async function syncMuseAvatar(museName) {
  if (isMakeFun) return;
  const imgEl = findMuseAvatarElement(museName);
  if (!imgEl) return;
  const src = imgEl.currentSrc || imgEl.src;
  if (!src || src === lastSentAvatarSrc) return;

  let data = await fetchAsBase64(src);
  if (!data || !data.base64) {
    data = imageToBase64ViaCanvas(imgEl);
  }
  if (data && data.base64) {
    lastSentAvatarSrc = src;
    safePostMessage({ type: 'avatar', dataBase64: data.base64 });
  }
}

function extractPrize(rawText) {
  const head = (rawText || '').slice(0, 700);
  const dollarMatch = head.match(/\$\s?\d{1,3}(?:,\d{3})*(?:\.\d{1,2})?/);
  if (dollarMatch) return dollarMatch[0].replace(/\s+/g, '');
  const usdcMatch = head.match(/\b\d{1,3}(?:,\d{3})*(?:\.\d{1,2})?\s*USDC\b/i);
  if (usdcMatch) return usdcMatch[0].toUpperCase();
  return '';
}

function scrapeBountyPage() {
  const h1 = document.querySelector('h1');
  const title = (h1?.innerText || document.title || 'Bounty make.fun').trim();
  const mainEl = document.querySelector('main') || document.body;
  const rawText = (mainEl?.innerText || '').replace(/\n{3,}/g, '\n\n').trim();
  return {
    title,
    url: window.location.href,
    prize: extractPrize(rawText),
    text: rawText.slice(0, 2800)
  };
}

function fillBountySubmission(answerText) {
  const fillNow = () => {
    const input = findChatInput();
    if (input) {
      input.scrollIntoView({ behavior: 'smooth', block: 'center' });
      setInputText(input, answerText);
      safePostMessage({
        type: 'bounty_filled',
        success: true,
        message: 'Laporan ditempel ke kotak submit make.fun!'
      });
      return true;
    }
    return false;
  };

  if (fillNow()) return;

  const buttons = [...document.querySelectorAll('button, a')];
  const openBtn = buttons.find(b => /submit an entry|enter bounty|submit entry/i.test(b.innerText || ''));
  if (openBtn) {
    openBtn.click();
    setTimeout(() => {
      if (!fillNow()) {
        safePostMessage({
          type: 'bounty_filled',
          success: false,
          message: 'Kotak submit belum tampil. Teks sudah disalin ke clipboard.'
        });
      }
    }, 800);
  } else {
    safePostMessage({
      type: 'bounty_filled',
      success: false,
      message: 'Buka dulu form Submit entry. Teks sudah disalin ke clipboard.'
    });
  }
}

function grabLatestReport() {
  let raw = (document.body.innerText || '').trim();
  const footerIdx = raw.search(/\n?\s*(Kirim pesan|Send a message|Send message)/i);
  if (footerIdx !== -1) raw = raw.slice(0, footerIdx);

  const marker = '[AKHIR MEMO]';
  const lastMarkerIdx = raw.lastIndexOf(marker);
  let excerpt = lastMarkerIdx !== -1
    ? raw.slice(lastMarkerIdx + marker.length)
    : raw.slice(-1600);

  excerpt = excerpt
    .replace(/^\s*\.{3}\s*$/gm, '')
    .replace(/\n{3,}/g, '\n\n')
    .trim();

  safePostMessage({
    type: 'report_grabbed',
    text: excerpt.slice(0, 2200)
  });
}

function dispatchMemo(msg) {
  const museName = msg.museName || '';
  syncMuseAvatar(museName);

  const input = findChatInput();
  if (!input) {
    safePostMessage({
      type: 'memo_dispatched',
      success: false,
      message: 'Kotak chat belum terlihat. Pastikan sudah login dan buka ruang chat staf ini.'
    });
    return;
  }

  setInputText(input, msg.text || '');
  setTimeout(() => {
    triggerSend(input);
    setTimeout(() => {
      const stillFilled = getInputText(input).length > 10;
      if (stillFilled) {
        clickSendButtonNear(input);
      }
      setTimeout(() => {
        const cleared = getInputText(input).length <= 10;
        safePostMessage({
          type: 'memo_dispatched',
          success: cleared,
          message: cleared
            ? 'Surat tugas terkirim ke cloud! Kamu bebas tutup APK.'
            : 'Teks sudah masuk ke kotak chat, silakan tekan tombol kirim manual.'
        });
      }, 500);
    }, 800);
  }, 120);
}

function handleNativeMessage(msg) {
  if (!msg) return;

  if (msg.type === 'scrape_bounty') {
    const data = scrapeBountyPage();
    safePostMessage({
      type: 'bounty_scraped',
      title: data.title,
      url: data.url,
      prize: data.prize,
      text: data.text
    });
    return;
  }

  if (msg.type === 'fill_bounty') {
    fillBountySubmission(msg.text || '');
    return;
  }

  if (msg.type === 'grab_report') {
    grabLatestReport();
    return;
  }

  if (msg.type === 'dispatch_memo') {
    dispatchMemo(msg);
  }
}

connectPort();
if (!isMakeFun) {
  setTimeout(() => syncMuseAvatar(''), 3000);
}
