package com.mju.campus.platform.web

internal fun signListScript(): String = """
    (function () {
      function post(url, body) {
        try {
          var x = new XMLHttpRequest();
          x.open('POST', url, false);
          x.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded;charset=UTF-8');
          x.setRequestHeader('X-Requested-With', 'XMLHttpRequest');
          x.send(body);
          return x.responseText || '';
        } catch (e) { return ''; }
      }
      var t = post('/v2/apis/active/student/activelist',
        'fid=0&time=' + Date.now());
      if (t && t.charAt(0) === '{') return t;
      t = post('/v1/activity/list', 'fid=0&time=' + Date.now());
      if (t && t.charAt(0) === '{') return t;
      return '';
    })()
""".trimIndent()
