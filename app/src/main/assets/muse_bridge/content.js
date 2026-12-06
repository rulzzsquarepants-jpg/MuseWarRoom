const port = browser.runtime.connectNative("muse_bridge");
let lastSentAvatarSrc = '';

function findChatInput() {
  const candidates = [
    ...document.querySelectorAll('textarea'),
    ...document.querySelectorAll('[contenteditable="true"]'),
    ...document.querySelectorAll('input[type="text"]')
  ];
  return candidates.find(el => {
    const rect = el.getBoundingClientRect();
    return rect.width > 50 && rect.height > 15 && !el.disabled;
  });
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
    el.innerText = text;
    el.dispatchEvent(new Event('input', { bubbles: true }));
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

    // 1. Cari input[type="file"] di halaman
    const fileInputs = [...document.querySelectorAll('input[type="file"]')];
    if (fileInputs.length > 0) {
      const targetInput = fileInputs[fileInputs.length - 1];
      targetInput.files = dt.files;
      targetInput.dispatchEvent(new Event('input', { bubbles: true }));
      targetInput.dispatchEvent(new Event('change', { bubbles: true }));
      return true;
    }

    // 2. Fallback: simulasi drag & drop ke area chat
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

function triggerSend(el) {
  el.dispatchEvent(new KeyboardEvent('keydown', {
    key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true
  }));

  setTimeout(() => {
    const stillHasText = (el.value || el.innerText || '').trim().length > 0;
    if (stillHasText) {
      const form = el.closest('form') || el.parentElement?.parentElement;
      const buttons = form ? [...form.querySelectorAll('button')] : [];
      const sendBtn = buttons.reverse().find(b => !b.disabled);
      if (sendBtn) sendBtn.click();
    }
  }, 200);
}

function cleanReplyText(raw) {
  let text = raw || '';

  const footerMatch = text.search(/\n?\s*(Kirim pesan|Send a message|Send message)/i);
  if (footerMatch !== -1) {
    text = text.slice(0, footerMatch);
  }

  text = text
    .replace(/^\s*Anda:\s*/gim, '')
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
  const tail = fullText.slice(-300).toLowerCase();
  return (
    tail.includes('masih mengirim') ||
    tail.includes('mengirim...') ||
    tail.includes('sedang bekerja') ||
    tail.includes('sedang mengetik') ||
    tail.includes('sedang memproses') ||
    tail.includes('sending') ||
    tail.includes('thinking') ||
    tail.includes('generating')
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
    if (!src || src.startsWith('data:image/svg')) continue;

    const rect = img.getBoundingClientRect();
    const w = rect.width || img.naturalWidth || 0;
    const h = rect.height || img.naturalHeight || 0;
    if (w < 22 || h < 22 || w > 180 || h > 180) continue;

    const ratio = w / h;
    if (ratio < 0.7 || ratio > 1.4) continue;

    const meta = `${img.alt || ''} ${img.className || ''} ${img.parentElement?.className || ''} ${src}`.toLowerCase();
    if (meta.includes('favicon') || meta.includes('logo') || meta.includes('google')) continue;

    let score = 1;
    if (nameLower && meta.includes(nameLower)) score += 10;
    if (/(avatar|profile|character|agent|muse|bot|portrait)/i.test(meta)) score += 5;

    const style = window.getComputedStyle(img);
    const br = parseFloat(style.borderRadius || '0');
    if (style.borderRadius?.includes('%') || br >= 12) score += 3;

    if (rect.top >= 0 && rect.top <= window.innerHeight) score += 2;

    if (score > bestScore) {
      bestScore = score;
      bestEl = img;
    }
  }

  return bestEl;
}

async function syncMuseAvatar(museName) {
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
    port.postMessage({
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
    const isDownload = el.hasAttribute('download')
      || href.startsWith('blob:')
      || fileExtRegex.test(href)
      || /download|export|file|artifact/i.test(href);
    return isDownload;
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

function waitForReply(beforeText, sentPrompt, anchor, beforeSnap, museName) {
  let lastClean = '';
  let stableCount = 0;
  let elapsed = 0;
  let finishing = false;

  const timer = setInterval(async () => {
    if (finishing) return;
    elapsed += 500;
    const currentText = (document.body.innerText || '').trim();

    if (isPageBusy(currentText)) {
      stableCount = 0;
      if (elapsed >= 90000) {
        finishing = true;
        clearInterval(timer);
        await syncMuseAvatar(museName);
        const attachments = await collectNewAttachments(beforeSnap);
        port.postMessage({
          type: 'reply',
          text: lastClean || '[Waktu tunggu habis]',
          attachments
        });
      }
      return;
    }

    let afterPrompt = '';
    const anchorIdx = anchor ? currentText.lastIndexOf(anchor) : -1;
    if (anchorIdx !== -1) {
      afterPrompt = currentText.slice(anchorIdx + anchor.length);
    } else if (currentText.length > beforeText.length) {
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

    if (stableCount >= 2 || elapsed >= 90000) {
      finishing = true;
      clearInterval(timer);
      await syncMuseAvatar(museName);
      const attachments = await collectNewAttachments(beforeSnap);
      port.postMessage({
        type: 'reply',
        text: lastClean || (attachments.length > 0 ? '[Mengirim lampiran]' : '[Belum ada balasan terbaca]'),
        attachments
      });
    }
  }, 500);
}

setTimeout(() => syncMuseAvatar(''), 3000);
setTimeout(() => syncMuseAvatar(''), 7000);

port.onMessage.addListener((msg) => {
  if (msg && msg.type === 'send') {
    const museName = msg.museName || '';
    syncMuseAvatar(museName);

    const input = findChatInput();
    if (!input) {
      port.postMessage({
        type: 'reply',
        text: '[Kotak chat tidak ditemukan. Buka tab Muse ini dulu]',
        attachments: []
      });
      return;
    }

    const beforeText = (document.body.innerText || '').trim();
    const beforeSnap = snapshotMedia();
    const anchor = msg.anchor || '';
    const outgoingAtts = Array.isArray(msg.attachments) ? msg.attachments : [];

    const hasAttached = attachFilesToPage(outgoingAtts, input);
    const sendDelay = hasAttached ? 1500 : 120;

    setInputText(input, msg.text);
    setTimeout(() => {
      triggerSend(input);
      waitForReply(beforeText, msg.text, anchor, beforeSnap, museName);
    }, sendDelay);
  }
});
