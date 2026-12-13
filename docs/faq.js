const search = document.querySelector(".faq-search");
const input = search.querySelector("input");
const clear = search.querySelector("button");
const status = document.querySelector("#faq-status");
const empty = document.querySelector("#faq-empty");
const faq = document.querySelector("#questions");
const formatter = new Intl.NumberFormat(document.documentElement.lang);

function normalize(text) {
  return text.toLowerCase().normalize("NFKC")
    .replace(/[يىئ]/g, "ی").replace(/ك/g, "ک").replace(/[آأإٱ]/g, "ا")
    .replace(/[ةۀ]/g, "ه").replace(/ؤ/g, "و")
    .replace(/[۰-۹٠-٩]/g, digit => String(digit.charCodeAt(0) & 15))
    .replace(/[\p{M}\p{Cf}ـ’']/gu, "")
    .replace(/[^\p{L}\p{N}]+/gu, " ").trim();
}

const commonWords = new Set("ایا چطور چگونه چرا وقتی من روی را به در و از برای با که چه is does do my the a i how to and on in for can why not it".split(" "));
const topics = [...faq.querySelectorAll("section")].map(section => ({
  section,
  entries: [...section.querySelectorAll("details")].map(item => {
    const body = [...item.querySelectorAll("summary, .faq-answer :is(p, ol, figcaption)")]
      .map(node => node.textContent);
    const text = normalize([item.dataset.keywords, ...body].join(" "));
    return { item, words: new Set(text.split(" ")), joined: text.replace(/ /g, "") };
  })
}));

function filter() {
  const query = normalize(input.value);
  const words = query ? query.split(" ") : [];
  const keywords = words.filter(word => !commonWords.has(word));
  const terms = keywords.length ? keywords : words;
  let count = 0;
  for (const { section, entries } of topics) {
    let visible = 0;
    for (const { item, words, joined } of entries) {
      const match = terms.every(term => term.length > 2 ? joined.includes(term) : words.has(term));
      item.hidden = !match;
      if (match) visible++;
    }
    section.hidden = !visible;
    count += visible;
  }
  status.textContent = query ? status.dataset.results.replace("{count}", formatter.format(count)) : "";
  empty.hidden = count > 0;
  clear.hidden = input.value.length === 0;
}

function resetSearch() {
  input.value = "";
  filter();
}

function openTarget(target) {
  if (!target || (!target.matches(".faq-list") && !target.matches(".faq-list details"))) return;
  if (target.hidden) resetSearch();
  if (target.matches("details")) target.open = true;
  target.scrollIntoView();
}

function openHash() {
  openTarget(document.getElementById(location.hash.slice(1)));
}

input.addEventListener("input", filter);
input.addEventListener("keydown", event => {
  if (event.key === "Escape" && input.value) {
    event.preventDefault();
    resetSearch();
  }
});
clear.addEventListener("click", () => {
  resetSearch();
  input.focus();
});
document.querySelector("#faq-empty button").addEventListener("click", () => {
  resetSearch();
  input.focus();
});
search.addEventListener("submit", event => {
  event.preventDefault();
  const first = faq.querySelector("details:not([hidden]) summary");
  if (input.value.trim() && first) first.focus();
});
document.querySelector(".faq-topics").addEventListener("click", event => {
  if (!event.target.closest("a") || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
  resetSearch();
});
faq.addEventListener("click", event => {
  const link = event.target.closest('a[href^="#"]');
  if (!link || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
  const target = document.getElementById(link.hash.slice(1));
  if (target?.hidden) resetSearch();
});
window.addEventListener("hashchange", openHash);
search.hidden = false;
filter();
openHash();
