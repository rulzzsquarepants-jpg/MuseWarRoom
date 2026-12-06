const port = browser.runtime.connectNative("muse_bridge");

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
  }, 400);
}

function cleanReplyText(raw) {
  let text = raw || '';

  // Potong teks UI bagian bawah mulai dari "Kirim pesan" atau "Send message"
  const footerMatch = text.search(/\n?\s*(Kirim pesan|Send a message|Send message)/i);
  if (footerMatch !== -1) {
    text = text.slice(0, footerMatch);
  }

  // Buang label status/UI yang sering nyangkut
  text = text
    .replace(/^\s*Anda:\s*/gim, '')
    .replace(/\bsedang bekerja\b/gi, '')
    .replace(/\bworking\.\.\.\b/gi, '')
    .replace(/\n{3,}/g, '\n\n')
    .trim();

  return text;
}

function isPageBusy(fullText) {
  const tail = fullText.slice(-250).toLowerCase();
  return (
    tail.includes('sedang bekerja') ||
    tail.includes('sedang mengetik') ||
    tail.includes('thinking') ||
    tail.includes('generating')
  );
}

function waitForReply(beforeText, sentPrompt, anchor) {
  let lastClean = '';
  let stableCount = 0;
  let elapsed = 0;

  const timer = setInterval(() => {
    elapsed += 1500;
    const currentText = (document.body.innerText || '').trim();

    // Kalau Muse masih "sedang bekerja", terus tunggu jangan disalin dulu
    if (isPageBusy(currentText)) {
      stableCount = 0;
      if (elapsed >= 90000) {
        clearInterval(timer);
        port.postMessage({ type: 'reply', text: lastClean || '[Waktu tunggu habis]' });
      }
      return;
    }

    // Ambil teks persis SETELAH baris terakhir prompt kita
    let afterPrompt = '';
    const anchorIdx = anchor ? currentText.lastIndexOf(anchor) : -1;
    if (anchorIdx !== -1) {
      afterPrompt = currentText.slice(anchorIdx + anchor.length);
    } else if (currentText.length > beforeText.length) {
      afterPrompt = currentText.slice(beforeText.length).replace(sentPrompt, '');
    }

    const cleaned = cleanReplyText(afterPrompt);

    if (cleaned.length >= 2) {
      if (cleaned === lastClean) {
        stableCount++;
      } else {
        lastClean = cleaned;
        stableCount = 0;
      }
    }

    if (stableCount >= 2 || elapsed >= 90000) {
      clearInterval(timer);
      port.postMessage({
        type: 'reply',
        text: lastClean || '[Belum ada balasan terbaca]'
      });
    }
  }, 1500);
}

port.onMessage.addListener((msg) => {
  if (msg && msg.type === 'send') {
    const input = findChatInput();
    if (!input) {
      port.postMessage({
        type: 'reply',
        text: '[Kotak chat tidak ditemukan. Buka tab Muse ini dulu]'
      });
      return;
    }
    const beforeText = (document.body.innerText || '').trim();
    const anchor = msg.anchor || '';
    setInputText(input, msg.text);
    setTimeout(() => {
      triggerSend(input);
      waitForReply(beforeText, msg.text, anchor);
    }, 350);
  }
});
