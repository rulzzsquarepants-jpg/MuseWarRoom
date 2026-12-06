const port = browser.runtime.connectNative("muse_bridge");
const isMakeFun = window.location.hostname.includes('make.fun');
let lastSentAvatarSrc = '';

function findChatInput() {
  const candidates = [
    ...document.querySelectorAll('textarea'),
    ...document.querySelectorAll('[contenteditable="true"]'),
    ...document.querySelectorAll('input[type="text"]')
  ];
  return candidates.find(el => {
    const rect = el.getBoundingClientRect();
    const ph = (el.getAttribute('placeholder') || '').toLowerCase();
    if (ph.includes('search') || ph.includes('cari')) return false;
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
    port.postMessage({
      type: 'avatar',
      dataBase64: data.base64
    });
  }
}

async function collectNewAttachments(beforeSnap) {
  const attachments = [];
  const fileExtRegex = /\.(pdf|docx?|xlsx?|pptx?|csv|txt|zip|rar|mp4|mp3|wav|png|jpe?g|webp|gif)(\?
