// Copy-to-clipboard for the referral link. The pages carry no inline script, so a
// strict Content-Security-Policy (script-src 'self') holds.
document.addEventListener('click', function (e) {
  var b = e.target.closest ? e.target.closest('[data-lp-copy]') : null;
  if (!b || !navigator.clipboard) return;
  navigator.clipboard.writeText(b.getAttribute('data-lp-copy')).then(function () {
    var t = b.textContent; b.textContent = 'Copied'; setTimeout(function () { b.textContent = t; }, 1500);
  });
});
