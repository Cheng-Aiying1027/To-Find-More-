// 在闲鱼搜索页上下文执行:读取页面已渲染的真实商品卡片(标题+价格)。
// 与安卓 MainActivity.buildDomExtractScript 完全同源,只读取 DOM 文本,不构造签名请求。
// 返回一个 Promise,轮询抓到 >=25 条或累计 12 秒后 resolve。
(function () {
  return new Promise(function (resolve) {
    function grabOnce() {
      var out = [], seen = {};
      var nodes = document.querySelectorAll('a,div,span');
      for (var i = 0; i < nodes.length; i++) {
        var el = nodes[i];
        var t = (el.innerText || '').trim();
        if (!t || t.length < 6 || t.length > 400) continue;
        var pm = t.match(/[¥￥]\s*([0-9][0-9,]*(?:\.[0-9]+)?)/);
        if (!pm) continue;
        var price = parseFloat(pm[1].replace(/,/g, ''));
        if (!price || price < 10 || price > 9999999) continue;
        var lines = t.split('\n').map(function (x) { return x.trim(); }).filter(function (x) { return x.length > 0; });
        var title = '';
        for (var j = 0; j < lines.length; j++) {
          var L = lines[j];
          var cut = L.search(/[¥￥]/);
          if (cut >= 0) {
            var head = L.slice(0, cut).replace(/\s+/g, ' ').trim();
            if (head.length > title.length) title = head;
            continue;
          }
          if (L.length > (title || '').length) title = L;
        }
        if (title.length < 4) {
          var head2 = t.replace(/[¥￥][0-9,.]+/g, '').replace(/\s+/g, ' ').trim();
          if (head2.length >= 4) title = head2;
        }
        if (!title || title.length < 4) continue;
        var key = title + '@' + price;
        if (seen[key]) continue;
        seen[key] = 1;
        out.push({ title: title, price: price });
      }
      return out;
    }
    var tries = 0, best = [];
    var iv = setInterval(function () {
      tries++;
      try { var r = grabOnce(); if (r.length > best.length) best = r; } catch (e) {}
      if (best.length >= 25 || tries >= 24) {
        clearInterval(iv);
        resolve({ data: best, __dom: true, __tries: tries });
      }
    }, 500);
  });
})();
