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

function base64ToFile(base64, filename, mimeType) {
  const byteChars = atob(base64);
  const byteNums = new Array(byteChars.length);
  for (let i = 0; i < byteChars.length; i++) {
    byteNums[i] = byteChars.charCodeAt(i);
  }
  const byteArray = new Uint8Array(byteNums);
  return new File([byteArray], filename, { type: mimeType || 'application/octet-stream' });
}

function attachFilesToPage(attachments, inputEl) {
  if (!attachments || attachments.length === 0) return false;
  try {
    const dt = new DataTransfer();
    for (const att of attachments) {
      if (!att.dataBase64) continue;
      const file = base64ToFile(att.dataBase64, att.name || 'file', att.mimeType);
      dt.items.add(file);
    }
    if (dt.files.length === 0) return false;

    const fileInputs = [...document.querySelectorAll('input[type="file"]')];
    if (fileInputs.length > 0) {
      const targetInput = fileInputs[fileInputs.length - 1];
      targetInput.files = dt.files;
      targetInput.dispatchEvent(new Event('input', { bubbles: true }));
      targetInput.dispatchEvent(new Event('change', { bubbles: true }));
      return true;
    }

    const dropTarget = inputEl?.closest('form') || inputEl?.parentElement || document.body;
    const dropEvent = new DragEvent('drop', {
      bubbles: true,
      cancelable: true,
      dataTransfer: dt
    });
    dropTarget.dispatchEvent(dropEvent);
    return true;
  } catch (_) {
    return false;
  }
}

function clickSendButtonNear(el) {
  const container = el.closest('form') || el.parentElement?.parentElement?.parentElement || document.body;
  const buttons = [...container.querySelectorAll('button:not([disabled])')];
  const sendBtn = buttons.reverse().find(b => {
    const label = `${b.getAttribute('aria-label') || ''} ${b.getAttribute('title') || ''} ${b.innerText || ''}`.toLowerCase();
    if (/(attach|upload|plus|add|mic|voice|record|call|menu)/i.test(label)) return false;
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
  }, 650);
}

function cleanReplyText(raw) {
  let text = raw || '';

  const footerMatch = text.search(/\n?\s*(Kirim pesan|Send a message|Send message)/i);
  if (footerMatch !== -1) {
    text = text.slice(0, footerMatch);
  }

  text = text
    .replace(/^\s*Anda:\s*/gim, '')
    .replace(/^\s*\.{3}\s*$/gm, '')
    .replace(/\bmasih mengirim\b/gi, '')
    .replace(/\bmengirim\.\.\.\b/gi, '')
    .replace(/\bsedang bekerja\b/gi, '')
    .replace(/\bsedang mengetik\b/gi, '')
    .replace(/\bsedang memproses\b/gi, '')
    .replace(/\bworking\.\.\.\b/gi, '')
    .replace(/\n{3,}/g, '\n\n')
    .trim();

  return text;
}

function isPageBusy(fullText) {
  const tail = fullText.slice(-400).toLowerCase();
  return (
    tail.includes('masih mengirim') ||
    tail.includes('mengirim...') ||
    tail.includes('sedang bekerja') ||
    tail.includes('sedang mengetik') ||
    tail.includes('sedang memproses') ||
    tail.includes('sedang mencari') ||
    tail.includes('sedang menjalankan') ||
    tail.includes('sending') ||
    tail.includes('thinking') ||
    tail.includes('generating') ||
    tail.includes('searching') ||
    tail.includes('running') ||
    tail.includes('loading')
  );
}

function snapshotMedia() {
  const imgs = new Set(
    [...document.querySelectorAll('img')]
      .map(el => el.currentSrc || el.src)
      .filter(Boolean)
  );
  const links = new Set(
    [...document.querySelectorAll('a[href]')]
      .map(el => el.href)
      .filter(Boolean)
  );
  return { imgs, links };
}

async function fetchAsBase64(url, maxBytes = 4 * 1024 * 1024) {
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

  let data = await fetchAsBase64(src, 2 * 1024 * 1024);
  if (!data || !data.base64) {
    data = imageToBase64ViaCanvas(imgEl);
  }
  if (data && data.base64) {
    lastSentAvatarSrc = src;
    safePostMessage({
      type: 'avatar',
      dataBase64: data.base64
    });
  }
}

async function collectNewAttachments(beforeSnap) {
  const attachments = [];
  const fileExtRegex = /\.(pdf|docx?|xlsx?|pptx?|csv|txt|zip|rar|mp4|mp3|wav|png|jpe?g|webp|gif)(\?|$)/i;

  const newImgs = [...document.querySelectorAll('img')].filter(el => {
    const src = el.currentSrc || el.src;
    if (!src || beforeSnap.imgs.has(src)) return false;
    const w = el.naturalWidth || el.getBoundingClientRect().width;
    const h = el.naturalHeight || el.getBoundingClientRect().height;
    return w >= 90 && h >= 90;
  }).slice(0, 3);

  for (let i = 0; i < newImgs.length; i++) {
    const imgEl = newImgs[i];
    const src = imgEl.currentSrc || imgEl.src;
    let data = await fetchAsBase64(src);
    if (!data || !data.base64) {
      data = imageToBase64ViaCanvas(imgEl);
    }
    const ext = data?.mime?.includes('jpeg') ? 'jpg'
      : data?.mime?.includes('webp') ? 'webp'
      : 'png';
    attachments.push({
      type: 'image',
      name: (imgEl.alt && imgEl.alt.trim().length > 1 ? imgEl.alt.trim().slice(0, 30) : `foto_${i + 1}`) + `.${ext}`,
      url: src.startsWith('http') ? src : '',
      dataBase64: data?.base64 || ''
    });
  }

  const newLinks = [...document.querySelectorAll('a[href]')].filter(el => {
    const href = el.href;
    if (!href || beforeSnap.links.has(href)) return false;
    return el.hasAttribute('download')
      || href.startsWith('blob:')
      || fileExtRegex.test(href)
      || /download|export|file|artifact/i.test(href);
  }).slice(0, 4);

  for (let i = 0; i < newLinks.length; i++) {
    const a = newLinks[i];
    const href = a.href;
    const rawName = (a.getAttribute('download') || a.innerText || '').trim();
    const fallbackName = href.split('/').pop()?.split('?')[0] || `file_${i + 1}`;
    const name = (rawName.length > 0 && rawName.length <= 60) ? rawName : fallbackName;

    let dataBase64 = '';
    if (href.startsWith('blob:')) {
      const blobData = await fetchAsBase64(href);
      dataBase64 = blobData?.base64 || '';
    }

    attachments.push({
      type: 'file',
      name,
      url: href.startsWith('http') ? href : '',
      dataBase64
    });
  }

  return attachments;
}

function waitForReply(beforeText, sentPrompt, anchor, beforeSnap, museName, isDeepMode) {
  let lastClean = '';
  let stableCount = 0;
  let elapsed = 0;
  let finishing = false;
  const POLL_MS = 300;
  const MAX_WAIT_MS = isDeepMode ? 300000 : 90000;
  const REQUIRED_STABLE = isDeepMode ? 5 : 2;

  const timer = setInterval(async () => {
    if (finishing) return;
    elapsed += POLL_MS;
    if (elapsed < 600) return;

    const currentText = (document.body.innerText || '').trim();

    if (isPageBusy(currentText)) {
      stableCount = 0;
      if (elapsed >= MAX_WAIT_MS) {
        finishing = true;
        clearInterval(timer);
        await syncMuseAvatar(museName);
        const attachments = await collectNewAttachments(beforeSnap);
        safePostMessage({
          type: 'reply',
          text: lastClean || (isDeepMode ? '[Waktu tunggu habis (5 menit)]' : '[Waktu tunggu habis]'),
          attachments
        });
      }
      return;
    }

    let afterPrompt = '';
    const anchorIdx = anchor ? currentText.lastIndexOf(anchor) : -1;
    if (anchorIdx !== -1) {
      afterPrompt = currentText.slice(anchorIdx + anchor.length);
    } else if (currentText.length > beforeText.length + 10) {
      afterPrompt = currentText.slice(beforeText.length).replace(sentPrompt, '');
    }

    const cleaned = cleanReplyText(afterPrompt);
    const hasNewImg = [...document.querySelectorAll('img')].some(el => {
      const src = el.currentSrc || el.src;
      return src && !beforeSnap.imgs.has(src) && (el.naturalWidth || 0) >= 90;
    });

    if (cleaned.length >= 2 || hasNewImg) {
      if (cleaned === lastClean) {
        stableCount++;
      } else {
        lastClean = cleaned;
        stableCount = 0;
      }
    }

    if (stableCount >= REQUIRED_STABLE || elapsed >= MAX_WAIT_MS) {
      finishing = true;
      clearInterval(timer);
      await syncMuseAvatar(museName);
      const attachments = await collectNewAttachments(beforeSnap);
      safePostMessage({
        type: 'reply',
        text: lastClean || (attachments.length > 0 ? '[Mengirim lampiran]' : '[Belum ada balasan terbaca]'),
        attachments
      });
    }
  }, POLL_MS);
}

function scrapeBountyPage() {
  const h1 = document.querySelector('h1');
  const title = (h1?.innerText || document.title || 'Bounty make.fun').trim();
  const mainEl = document.querySelector('main') || document.body;
  const rawText = (mainEl?.innerText || '').replace(/\n{3,}/g, '\n\n').trim();
  return {
    title,
    url: window.location.href,
    text: rawText.slice(0, 2600)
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
        message: 'Jawaban ditempel ke kotak submit! Silakan cek lalu tekan Submit.'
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
          message: 'Kotak submit belum tampil. Jawaban sudah disalin—tempel manual ya.'
        });
      }
    }, 800);
  } else {
    safePostMessage({
      type: 'bounty_filled',
      success: false,
      message: 'Buka dulu halaman Submit entry. Jawaban sudah disalin ke clipboard.'
    });
  }
}

function handleNativeMessage(msg) {
  if (!msg) return;

  if (msg.type === 'scrape_bounty') {
    const data = scrapeBountyPage();
    safePostMessage({
      type: 'bounty_scraped',
      title: data.title,
      url: data.url,
      text: data.text
    });
    return;
  }

  if (msg.type === 'fill_bounty') {
    fillBountySubmission(msg.text || '');
    return;
  }

  if (msg.type === 'send') {
    const museName = msg.museName || '';
    syncMuseAvatar(museName);

    const input = findChatInput();
    if (!input) {
      safePostMessage({
        type: 'reply',
        text: '[Kotak chat belum terlihat. Buka tab Muse ini lalu pilih obrolan dulu]',
        attachments: []
      });
      return;
    }

    const beforeText = (document.body.innerText || '').trim();
    const beforeSnap = snapshotMedia();
    const anchor = msg.anchor || '';
    const outgoingAtts = Array.isArray(msg.attachments) ? msg.attachments : [];

    const hasAttached = attachFilesToPage(outgoingAtts, input);
    const sendDelay = hasAttached ? 1400 : 100;

    setInputText(input, msg.text);
    setTimeout(() => {
      triggerSend(input);
      waitForReply(beforeText, msg.text, anchor, beforeSnap, museName, !!msg.isDeepMode);
    }, sendDelay);
  }
}

connectPort();
if (!isMakeFun) {
  setTimeout(() => syncMuseAvatar(''), 3500);
}
