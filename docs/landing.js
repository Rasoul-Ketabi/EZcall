const header = document.querySelector('.site-header');
const hero = document.querySelector('.hero');

function sizeHero() {
  hero.style.setProperty('--header-height', `${header.getBoundingClientRect().height}px`);
}

sizeHero();
new ResizeObserver(sizeHero).observe(header);

const dialog = document.querySelector('.guide-dialog');

if (typeof dialog.showModal === 'function') {
  const panels = new Map(Array.from(document.querySelectorAll('.guide-panel'), panel => [`#${panel.id}`, panel]));
  const body = dialog.querySelector('.guide-dialog-body');
  const close = dialog.querySelector('.guide-close');
  let trigger;

  for (const panel of panels.values()) {
    panel.hidden = true;
    body.append(panel);
  }

  function openGuide(panel, opener) {
    for (const item of panels.values()) item.hidden = item !== panel;
    dialog.setAttribute('aria-labelledby', panel.querySelector('h4').id);
    trigger = opener;
    if (!dialog.open) dialog.showModal();
    body.scrollTop = 0;
    close.focus();
  }

  for (const link of document.querySelectorAll('a[href^="#"]')) {
    const panel = panels.get(link.getAttribute('href'));
    if (!panel) continue;

    link.setAttribute('aria-haspopup', 'dialog');
    link.addEventListener('click', event => {
      if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
      event.preventDefault();
      openGuide(panel, link);
    });
  }

  function openLinkedGuide() {
    const panel = panels.get(location.hash);
    if (panel) openGuide(panel, document.querySelector(`.guide-card[href="${location.hash}"]`));
  }

  close.addEventListener('click', () => dialog.close());
  dialog.addEventListener('click', event => {
    if (event.target === dialog) dialog.close();
  });
  dialog.addEventListener('close', () => {
    const linked = panels.has(location.hash);
    if (linked) history.replaceState(history.state, '', '#audio-guides');
    trigger?.focus({ preventScroll: !linked });
  });
  window.addEventListener('hashchange', openLinkedGuide);
  openLinkedGuide();
}

if (navigator.clipboard?.writeText) {
  for (const button of document.querySelectorAll('[data-copy]')) {
    const source = document.querySelector(button.dataset.copy);
    const label = button.querySelector('[aria-live]');
    button.hidden = false;
    button.addEventListener('click', async () => {
      try {
        await navigator.clipboard.writeText(source.href ?? source.textContent.trim());
        label.textContent = button.dataset.copied;
      } catch {
        label.textContent = button.dataset.copyFailed;
      }
    });
  }
}
