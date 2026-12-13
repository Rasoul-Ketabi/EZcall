const header = document.querySelector('.site-header');
const menu = header.querySelector('.menu-toggle');
const navigation = document.getElementById('site-nav');

function setMenuExpanded(expanded) {
  menu.setAttribute('aria-expanded', expanded);
}

menu.hidden = false;
menu.addEventListener('click', () => setMenuExpanded(menu.getAttribute('aria-expanded') === 'false'));
navigation.addEventListener('click', event => {
  if (event.target.closest('a')) setMenuExpanded(false);
});
header.addEventListener('keydown', event => {
  if (event.key !== 'Escape' || menu.getAttribute('aria-expanded') !== 'true' || !menu.getClientRects().length) return;
  setMenuExpanded(false);
  menu.focus();
});
