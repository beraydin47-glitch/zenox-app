import os, json, re, urllib.parse as U, urllib.request as R
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
os.chdir(os.path.dirname(os.path.abspath(__file__)))
os.makedirs('apps', exist_ok=True)
UA = 'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36'
INJ = '''<script>addEventListener('click',e=>{var a=e.target.closest&&e.target.closest('a[href]');if(a&&!/^(javascript|#|mailto)/.test(a.getAttribute('href'))){e.preventDefault();location.href='/proxy?u='+encodeURIComponent(a.href)}},true);
addEventListener('submit',e=>{var f=e.target;if((f.method||'get').toLowerCase()=='get'){e.preventDefault();var u=new URL(f.action||location.href);new FormData(f).forEach((v,k)=>u.searchParams.set(k,v));location.href='/proxy?u='+encodeURIComponent(u)}},true);
parent.postMessage({t:'nav',url:%s,title:document.title},'*');addEventListener('load',()=>parent.postMessage({t:'nav',url:%s,title:document.title},'*'))</script>'''

class H(SimpleHTTPRequestHandler):
    def send(self, b, ct='text/plain'):
        self.send_response(200)
        self.send_header('Content-Type', ct)
        self.send_header('Content-Length', str(len(b)))
        self.end_headers()
        self.wfile.write(b)

    def do_GET(self):
        p = U.urlparse(self.path)
        q = U.parse_qs(p.query)
        if p.path == '/list':
            return self.send(json.dumps(sorted(os.listdir('apps'))).encode(), 'application/json')
        if p.path == '/del':
            try:
                os.remove('apps/' + os.path.basename(q['n'][0]))
            except Exception:
                pass
            return self.send(b'ok')
        if p.path == '/proxy':
            u = q['u'][0]
            try:
                r = R.urlopen(R.Request(u, headers={'User-Agent': UA, 'Accept-Language': 'tr,en'}), timeout=20)
                b = r.read()
                ct = r.headers.get('Content-Type', 'text/html')
                u = r.geturl()
            except Exception as e:
                b = ('Hata: %s' % e).encode()
                ct = 'text/plain; charset=utf-8'
            if 'text/html' in ct:
                s = b.decode('utf-8', 'ignore')
                s = re.sub(r'<meta[^>]+http-equiv=["\']?(content-security|x-frame)[^>]*>', '', s, flags=re.I)
                inj = '<base href="%s">' % u + INJ % (json.dumps(u), json.dumps(u))
                if re.search('<head', s, re.I):
                    s = re.sub(r'(<head[^>]*>)', lambda m: m.group(1) + inj, s, count=1, flags=re.I)
                else:
                    s = inj + s
                b = s.encode()
                ct = 'text/html; charset=utf-8'
            return self.send(b, ct)
        super().do_GET()

    def do_POST(self):
        n = os.path.basename(U.unquote(self.headers.get('X-Name', 'file')))
        open('apps/' + n, 'wb').write(self.rfile.read(int(self.headers['Content-Length'])))
        self.send(b'ok')

    def log_message(self, *a):
        pass

print('Zenox Internet Site calisiyor: http://localhost:8080')
ThreadingHTTPServer(('127.0.0.1', 8080), H).serve_forever()
