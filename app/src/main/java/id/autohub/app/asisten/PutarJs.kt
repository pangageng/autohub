package id.autohub.app.asisten

/**
 * Skrip yang dijalankan berulang di halaman layanan sampai judulnya main. Setiap panggilan hanya satu langkah menurut halaman
 * yang sedang tampil, dan menjawab keadaannya: tunggu, cari, pilih, profil, masuk, takcocok, takepisode, main.
 * Hanya menekan tombol yang juga bisa ditekan pengguna, dengan akun pengguna sendiri.
 */
object PutarJs {
    fun untuk(a: Aksi.Putar): String? = when (a.layanan) {
        Layanan.NETFLIX -> NETFLIX.replace("SEASON", (a.musim ?: 0).toString()).replace("EPISODE", (a.episode ?: 0).toString())
        Layanan.SPOTIFY -> SPOTIFY
        Layanan.YOUTUBE -> YOUTUBE
        Layanan.YOUTUBE_MUSIC -> YOUTUBE_MUSIC
        else -> null
    }?.replace("JUDUL", kutip(a.judul))

    private fun kutip(s: String) = org.json.JSONObject.quote(s)

    private const val NETFLIX = """(() => {
  const Q = JUDUL, S = SEASON, E = EPISODE, sudahCari = SUDAH_CARI, p = location.pathname;
  const n = s => (s || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^a-z0-9]+/g, ' ').trim();
  if (!/(^|\.)netflix\.com$/.test(location.hostname)) return 'tunggu';
  if (/\/(login|signup)/.test(p) || /^\/([a-z]{2}(-[a-z]{2})?\/?)?$/.test(p)) return 'masuk';
  if (document.querySelector('.list-profiles, .profile-gate-label, [data-uia="profile-choices"]')) return 'profil';
  if (/\/watch\/\d+/.test(p)) return 'main';
  if (/\/search/.test(p)) {
    const q = n(Q);
    let baik = null, nilai = 0;
    document.querySelectorAll('a[href*="/watch/"], a[href*="/title/"]').forEach(a => {
      const t = n(a.getAttribute('aria-label') || a.textContent), id = (a.href.match(/\/(?:watch|title)\/(\d+)/) || [])[1];
      if (!t || !id) return;
      const k = t === q ? 3 : (t.startsWith(q + ' ') ? 2 : (q.length > 4 && (' ' + t + ' ').includes(' ' + q + ' ') ? 1 : 0));
      if (k > nilai) { nilai = k; baik = id; }
    });
    if (!baik) return 'takcocok';
    location.href = (S || E ? '/title/' : '/watch/') + baik;
    return 'pilih';
  }
  if (/\/title\/\d+/.test(p) || /[?&]jbv=\d+/.test(location.search)) {
    if (!S && !E) return 'tunggu';
    const musim = s => { const m = (s || '').match(/(?:season|musim|part|bagian|volume|series)\s*(\d+)/i); return m ? +m[1] : 0; };
    const pilih = document.querySelector('[data-uia="dropdown-toggle"]');
    if (S && pilih && musim(pilih.textContent) !== S) {
      const isi = [...document.querySelectorAll('[data-uia="dropdown-menu"] li, [data-uia="dropdown-menu"] [role="menuitem"], [data-uia="dropdown-menu-item"]')];
      if (!isi.length) { pilih.click(); return 'takepisode'; }
      const x = isi.find(i => musim(i.textContent) === S);
      if (!x) return 'takepisode';
      (x.querySelector('a, button') || x).click(); return 'musim';
    }
    const kartu = [...document.querySelectorAll('[data-uia="titleCard--container"], .titleCardList--container')].filter(k => k.querySelector('.titleCard-title_index'));
    if (!kartu.length || (S > 1 && !pilih)) return 'takepisode';
    const k = kartu.find(k => parseInt(k.querySelector('.titleCard-title_index').textContent) === (E || 1));
    if (k) { k.click(); return 'episode'; }
    const lagi = document.querySelector('[data-uia="section-expandButton"], .section-expandButton');
    if (lagi) lagi.click();
    return 'takepisode';
  }
  if (sudahCari) return 'tunggu';
  location.href = '/search?q=' + encodeURIComponent(Q);
  return 'cari';
})()"""

    private const val SPOTIFY = """(() => {
  if (!/spotify\.com$/.test(location.hostname)) return 'tunggu';
  if (/accounts\./.test(location.hostname)) return 'masuk';
  const b = document.querySelector('[data-testid="top-result-card"] [data-testid="play-button"], [data-testid="tracklist-row"] button[aria-label]');
  if (b) { b.click(); return 'main'; }
  return 'takcocok';
})()"""

    private const val YOUTUBE = """(() => {
  if (/\/(watch|shorts)/.test(location.pathname)) return 'main';
  if (!/\/results/.test(location.pathname)) return 'tunggu';
  const a = [...document.querySelectorAll('a[href*="/watch?v="]')].find(a => !a.closest('ad-slot-renderer, ytm-promoted-video-renderer, ytm-promoted-sparkles-web-renderer, [class*="promoted"]'));
  if (!a) return 'takcocok';
  location.href = a.href; return 'pilih';
})()"""

    private const val YOUTUBE_MUSIC = """(() => {
  if (!/music\.youtube\.com$/.test(location.hostname)) return 'tunggu';
  const b = document.querySelector('ytmusic-card-shelf-renderer button[aria-label], ytmusic-responsive-list-item-renderer ytmusic-play-button-renderer');
  if (b) { b.click(); return 'main'; }
  return 'takcocok';
})()"""
}
