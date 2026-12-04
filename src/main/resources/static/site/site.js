// The public website's few interactive bits. Everything works without it; this only adds conveniences.
(function () {
  'use strict'

  // Home page demo: buttons switch between pre-made sets of memes (no AI call, nothing sent anywhere)
  document.querySelectorAll('[data-demo]').forEach(function (demo) {
    var chips = demo.querySelectorAll('[data-demo-topic]')
    var sets = demo.querySelectorAll('[data-demo-set]')
    chips.forEach(function (chip) {
      chip.addEventListener('click', function () {
        var topic = chip.getAttribute('data-demo-topic')
        chips.forEach(function (c) {
          c.setAttribute('aria-pressed', String(c === chip))
        })
        sets.forEach(function (s) {
          s.hidden = s.getAttribute('data-demo-set') !== topic
        })
        // the same topic in the form, ready to make real ones
        var input = demo.querySelector('input[name="topic"]')
        if (input) input.value = topic
      })
    })
  })

  // Templates page: filter the list as you type
  var filter = document.querySelector('[data-filter]')
  if (filter) {
    var cards = document.querySelectorAll('[data-name]')
    var none = document.querySelector('[data-filter-empty]')
    filter.addEventListener('input', function () {
      var q = filter.value.trim().toLowerCase()
      var shown = 0
      cards.forEach(function (card) {
        var match = !q || card.getAttribute('data-name').indexOf(q) !== -1
        card.hidden = !match
        if (match) shown++
      })
      if (none) none.hidden = shown !== 0
    })
  }

  // Template page on a phone: a "Make this meme" bar at the bottom once the real form has scrolled out of view
  var sticky = document.querySelector('[data-sticky-for]')
  var target = sticky && document.getElementById(sticky.getAttribute('data-sticky-for'))
  if (sticky && target && 'IntersectionObserver' in window) {
    new IntersectionObserver(function (entries) {
      var e = entries[0]
      sticky.hidden = e.isIntersecting || e.boundingClientRect.top > 0 // only once the form is above the screen
    }).observe(target.form || target)
  }

  // Phone menu (details/summary): close it with Escape or a click outside
  document.querySelectorAll('details.public-menu').forEach(function (menu) {
    document.addEventListener('keydown', function (e) {
      if (e.key === 'Escape' && menu.open) {
        menu.open = false
        menu.querySelector('summary').focus()
      }
    })
    document.addEventListener('click', function (e) {
      if (menu.open && !menu.contains(e.target)) menu.open = false
    })
  })

  // Light / dark, shared with the web app (localStorage "theme")
  function syncTheme() {
    var dark = document.documentElement.dataset.theme === 'dark'
    document.querySelectorAll('[data-theme-toggle]').forEach(function (b) {
      b.setAttribute('aria-pressed', String(dark))
    })
  }
  document.querySelectorAll('[data-theme-toggle]').forEach(function (b) {
    b.addEventListener('click', function () {
      var next = document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark'
      document.documentElement.dataset.theme = next
      try {
        localStorage.setItem('theme', next)
      } catch (e) {}
      syncTheme()
    })
  })
  syncTheme()

  // Language: the same page in the other language (the web app follows: its links carry lang=). The choice is
  // remembered like the web app's (localStorage "lang"), so the home page stops following the browser's language.
  function rememberLang(lang) {
    try {
      localStorage.setItem('lang', lang)
    } catch (e) {}
  }
  document.querySelectorAll('[data-lang-switch]').forEach(function (select) {
    var current = select.value
    select.addEventListener('change', function () {
      if (select.value !== current) {
        rememberLang(select.value)
        location.href = select.getAttribute('data-other')
      }
    })
  })
  document.querySelectorAll('.segmented a[hreflang]').forEach(function (link) {
    link.addEventListener('click', function () {
      rememberLang(link.getAttribute('hreflang'))
    })
  })

  // The account, like the web app's header (signed out: the Sign in buttons): only asked for when the visitor has used the app (its XSRF-TOKEN
  // cookie exists), so first-time visitors get no request and no cookie.
  var account = document.querySelector('[data-account]')
  var xsrf = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/)
  if (account && xsrf) {
    fetch('/api/web/me', { headers: { Accept: 'application/json' }, credentials: 'same-origin' })
      .then(function (r) {
        return r.ok ? r.json() : null
      })
      .then(function (user) {
        if (!user) return
        // signed in: no Sign in buttons; the name and picture instead, like the web app
        document.querySelectorAll('[data-sign-in]').forEach(function (el) {
          el.hidden = true
        })
        var name = user.name || user.email || ''
        var lang = document.documentElement.lang === 'it' ? 'it' : 'en'
        var signOut = lang === 'it' ? 'Esci' : 'Sign out'
        account.textContent = ''
        var link = document.createElement('a')
        link.href = '/app/profile'
        link.className = 'account-link'
        link.rel = 'nofollow'
        link.appendChild(avatar(user, 32))
        var span = document.createElement('span')
        span.className = 'account-name'
        span.textContent = name
        link.appendChild(span)
        account.appendChild(link)
        var out = document.createElement('button')
        out.type = 'button'
        out.className = 'quiet'
        out.textContent = signOut
        out.addEventListener('click', function () {
          var token = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/)
          fetch('/api/web/logout', {
            method: 'POST',
            credentials: 'same-origin',
            headers: token ? { 'X-XSRF-TOKEN': decodeURIComponent(token[1]) } : {},
          }).finally(function () {
            location.reload()
          })
        })
        account.appendChild(out)
        var phone = document.querySelector('[data-account-avatar]')
        if (phone) {
          phone.appendChild(avatar(user, 36))
          phone.hidden = false
        }
      })
      .catch(function () {
        /* stays "Sign in" */
      })
  }

  function avatar(user, size) {
    if (user.picture) {
      var img = document.createElement('img')
      img.className = 'avatar'
      img.src = user.picture
      img.alt = ''
      img.width = size
      img.height = size
      img.referrerPolicy = 'no-referrer'
      return img
    }
    var span = document.createElement('span')
    span.className = 'avatar avatar-initial'
    span.setAttribute('aria-hidden', 'true')
    span.style.width = size + 'px'
    span.style.height = size + 'px'
    span.textContent = (user.name || user.email || '?').charAt(0).toUpperCase()
    return span
  }
})()
