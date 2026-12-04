#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Temporary LAN-only motion stimulus and host-player telemetry, not a DELOS service."""
import argparse, hashlib, json, math, re, time, threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit

PAGE = r"""<!doctype html><html lang="en"><meta charset="utf-8"><title>DELOS moving-source fixture</title>
<style>body{margin:0;background:#111;color:white;font:18px sans-serif}button{padding:16px;margin:16px}#scene{position:relative;width:100vw;height:100vh;background:black}video{width:100%;height:100%;object-fit:contain}#hud{position:absolute;left:12px;bottom:12px;background:#000b;padding:8px;font:18px monospace}</style>
<button id="start">Start fullscreen 1080p60 loop</button><span>Keep this player foreground on the Windows Sunshine host. Silent test footage.</span>
<div id="scene"><video id="v" src="/delos-moving-1080p60.mp4" muted loop playsinline preload="auto"></video><div id="hud">Waiting for playback</div></div>
<script>
const v=document.querySelector('#v'), scene=document.querySelector('#scene'), hud=document.querySelector('#hud');
const runId=crypto.randomUUID ? crypto.randomUUID() : String(Date.now());
let frames=0,lastFrames=0,lastTime=performance.now(),lastDropped=0,callbacks=typeof v.requestVideoFrameCallback==='function';
function frame(){frames++;v.requestVideoFrameCallback(frame)} if(callbacks)v.requestVideoFrameCallback(frame);
document.querySelector('#start').onclick=async()=>{try{await scene.requestFullscreen();await v.play()}catch(e){hud.textContent='Playback/fullscreen failed: '+e.name}};
setInterval(()=>{const now=performance.now(),dt=(now-lastTime)/1000,q=v.getVideoPlaybackQuality ? v.getVideoPlaybackQuality() : null;
const sample={runId,frameRate:callbacks?(frames-lastFrames)/dt:null,frameCallbacks:frames,totalFrames:q?q.totalVideoFrames:null,droppedFrames:q?q.droppedVideoFrames:null,droppedDelta:q?q.droppedVideoFrames-lastDropped:null,width:v.videoWidth,height:v.videoHeight,fullscreen:document.fullscreenElement===scene,visible:!document.hidden,paused:v.paused,readyState:v.readyState,mediaTime:v.currentTime};
hud.textContent=`Source callback rate: ${sample.frameRate===null?'unavailable':sample.frameRate.toFixed(1)} FPS | player drops: ${sample.droppedFrames??'unavailable'} | fullscreen: ${sample.fullscreen}`;
fetch('/player-stats',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(sample)}).catch(()=>{});
lastFrames=frames;lastTime=now;if(q)lastDropped=q.droppedVideoFrames;},1000);
</script></html>"""

NUMBERS = {'frameRate','frameCallbacks','totalFrames','droppedFrames','droppedDelta','width','height','readyState','mediaTime'}
FLAGS = {'fullscreen','visible','paused'}

class Server(ThreadingHTTPServer):
    daemon_threads = True
    request_queue_size = 4
    def __init__(self, address, root, allowed, request_log=False):
        self.root = Path(root)
        self.allowed = set(allowed)
        self.request_log = request_log
        self.lock = threading.Lock()
        self.video = self.root / 'delos-moving-1080p60.mp4'
        self.player = self.root / 'player.html'
        if self.player.exists():
            if self.player.read_text() != PAGE:raise ValueError('Unexpected existing player.html; preserve it')
        else:
            with self.player.open('x') as player:player.write(PAGE)
        manifest = json.loads((self.root / 'SOURCE.json').read_text())
        with self.video.open('rb') as stream:
            assert hashlib.file_digest(stream, 'sha256').hexdigest() == manifest['sha256']
        super().__init__(address, Handler)

class Handler(BaseHTTPRequestHandler):
    def setup(self):
        super().setup()
        self.connection.settimeout(10)
    def log_message(self, *_):
        pass
    def log_request(self, code="-", size="-"):
        if self.server.request_log and not (self.command == 'POST' and code == 204):
            method=self.command if self.command in ('GET','HEAD','POST') else 'OTHER'
            path=json.dumps(urlsplit(getattr(self,'path','')).path or '/')[:180]
            print(f"SOURCE_HTTP peer={self.client_address[0]} method={method} status={code} path={path}",flush=True)
    def permitted(self):
        if self.client_address[0] in self.server.allowed:
            return True
        self.send_error(403)
        return False
    def do_HEAD(self):
        self.get(head=True)
    def do_GET(self):
        self.get(head=False)
    def get(self, head=False):
        if not self.permitted(): return
        path = urlsplit(self.path).path or '/'
        if path in ('/', '/player.html', '/index.html'):
            data = self.server.player.read_bytes()
            self.send_response(200); self.send_header('Content-Type','text/html; charset=utf-8')
            self.send_header('Content-Length',str(len(data))); self.send_header('Cache-Control','no-store'); self.end_headers()
            if not head:self.wfile.write(data)
            return
        if path == '/favicon.ico':
            self.send_response(204);self.send_header('Content-Length','0');self.end_headers();return
        if path != '/delos-moving-1080p60.mp4':
            self.send_error(404); return
        size=self.server.video.stat().st_size; start=0; end=size-1; status=200
        if self.headers.get('Range'):
            match=re.fullmatch(r'bytes=(\d+)-(\d*)',self.headers['Range'])
            if not match:self.send_error(416);return
            start=int(match[1]);end=int(match[2]) if match[2] else end
            if not 0<=start<=end<size:self.send_error(416);return
            status=206
        self.send_response(status);self.send_header('Content-Type','video/mp4');self.send_header('Accept-Ranges','bytes')
        self.send_header('Content-Length',str(end-start+1));self.send_header('Cache-Control','private, max-age=3600')
        if status==206:self.send_header('Content-Range',f'bytes {start}-{end}/{size}')
        self.end_headers()
        if not head:
            with self.server.video.open('rb') as stream:
                stream.seek(start);remaining=end-start+1
                while remaining:
                    chunk=stream.read(min(remaining,262144))
                    if not chunk:break
                    self.wfile.write(chunk);remaining-=len(chunk)
    def do_POST(self):
        if not self.permitted():return
        if urlsplit(self.path).path!='/player-stats':self.send_error(404);return
        try:
            size=int(self.headers.get('Content-Length','0'))
            if not 0<size<=4096:raise ValueError('Payload limit')
            data=json.loads(self.rfile.read(size))
            if not isinstance(data,dict):raise ValueError('Object required')
            if set(data)-NUMBERS-FLAGS-{'runId'}:raise ValueError('Unknown field')
            if not isinstance(data.get('runId'),str) or not 0<len(data['runId'])<=80:raise ValueError('Run identity')
            for key in FLAGS:
                if not isinstance(data.get(key),bool):raise ValueError('Flag')
            for key in NUMBERS:
                value=data.get(key)
                if value is not None and (type(value) not in (int,float) or abs(value)>1e12 or not math.isfinite(value)):raise ValueError('Metric')
            record=dict(received_monotonic_s=time.monotonic(),peer=self.client_address[0],data=data)
            with self.server.lock:
                with (self.server.root/'host-player.jsonl').open('a') as out:out.write(json.dumps(record)+'\n')
                temporary=self.server.root/'host-player-latest.tmp';temporary.write_text(json.dumps(record));temporary.replace(self.server.root/'host-player-latest.json')
        except (ValueError,TypeError,json.JSONDecodeError):self.send_error(400);return
        self.send_response(204);self.send_header('Content-Length','0');self.end_headers()

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('root',type=Path);parser.add_argument('--bind',required=True);parser.add_argument('--port',type=int,default=8765)
    parser.add_argument('--allow',action='append',default=['127.0.0.1'])
    parser.add_argument('--log-requests',action='store_true',help='Log only peer, method and HTTP status')
    args=parser.parse_args()
    with Server((args.bind,args.port),args.root,args.allow,args.log_requests) as server:
        print('Motion stimulus ready; no backend or credentials served',flush=True)
        server.serve_forever(poll_interval=.5)

if __name__=='__main__':main()
