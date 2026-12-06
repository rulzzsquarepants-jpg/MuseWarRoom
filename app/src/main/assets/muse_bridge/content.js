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

function waitForReply(beforeText, sentPrompt) {
  let lastText = '';
  let stableCount = 0;
  let elapsed = 0;

  const timer = setInterval(() => {
    elapsed += 1500;
    const currentText = (document.body.innerText || '').trim();
    const diff = currentText.length > beforeText.length
      ? currentText.slice(beforeText.length).trim()
      : '';

    const cleaned = diff.replace(sentPrompt, '').trim();

    if (cleaned.length > 5) {
      if (cleaned === lastText) {
        stableCount++;
      } else {
        lastText = cleaned;
        stableCount = 0;
      }
    }

    if (stableCount >= 3 || elapsed >= 60000) {
      clearInterval(timer);
      port.postMessage({
        type: 'reply',
        text: lastText || '[Belum ada balasan terbaca dari halaman ini]'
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
        text: '[Kotak chat tidak ditemukan. Pastikan tab Muse ini sudah membuka ruang obrolan]'
      });
      return;
    }
    const beforeText = (document.body.innerText || '').trim();
    setInputText(input, msg.text);
    setTimeout(() => {
      triggerSend(input);
      waitForReply(beforeText, msg.text);
    }, 300);
  }
});
