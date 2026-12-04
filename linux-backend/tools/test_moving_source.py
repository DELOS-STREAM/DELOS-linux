# SPDX-License-Identifier: GPL-3.0-or-later
import hashlib, importlib.util, json, tempfile, threading, unittest, http.client
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.error import HTTPError

spec=importlib.util.spec_from_file_location("moving_source",Path(__file__).with_name("serve-moving-source.py"))
module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)

class SourceServerTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.root=Path(self.temp.name)
        self.video=b'original-test-video-bytes'
        (self.root/'delos-moving-1080p60.mp4').write_bytes(self.video)
        (self.root/'SOURCE.json').write_text(json.dumps({'sha256':hashlib.sha256(self.video).hexdigest()}))
        self.server=module.Server(('127.0.0.1',0),self.root,['127.0.0.1'])
        self.thread=threading.Thread(target=self.server.serve_forever,daemon=True);self.thread.start()
        self.url='http://127.0.0.1:'+str(self.server.server_port)
    def tearDown(self):
        self.server.shutdown();self.server.server_close();self.thread.join(2);self.temp.cleanup()
    def post(self,payload):
        return urlopen(Request(self.url+'/player-stats',data=json.dumps(payload).encode(),headers={'Content-Type':'application/json'}),timeout=3)
    def test_player_document_and_aliases_match_actual_file(self):
        expected=(self.root/'player.html').read_bytes()
        self.assertIn(b'Start fullscreen 1080p60 loop',expected)
        for path in ('/','/player.html','/index.html'):
            with urlopen(self.url+path,timeout=3) as response:
                self.assertEqual(response.status,200);self.assertEqual(response.read(),expected)
        with urlopen(self.url+'/favicon.ico',timeout=3) as response:self.assertEqual(response.status,204)
    def test_absolute_request_target_without_path_serves_root(self):
        connection=http.client.HTTPConnection('127.0.0.1',self.server.server_port,timeout=3)
        try:
            connection.request('GET',self.url)
            response=connection.getresponse()
            self.assertEqual(response.status,200);self.assertEqual(response.read(),(self.root/'player.html').read_bytes())
        finally:connection.close()
    def test_range_and_unknown_path_do_not_expose_directory(self):
        with urlopen(Request(self.url+'/delos-moving-1080p60.mp4',headers={'Range':'bytes=2-8'}),timeout=3) as response:
            self.assertEqual(response.status,206);self.assertEqual(response.read(),self.video[2:9])
        with self.assertRaises(HTTPError) as caught:urlopen(self.url+'/../SOURCE.json',timeout=3)
        self.assertEqual(caught.exception.code,404);caught.exception.close()
    def test_invalid_ranges_and_disallowed_peer(self):
        with self.assertRaises(HTTPError) as caught:urlopen(Request(self.url+'/delos-moving-1080p60.mp4',headers={'Range':'bytes=999-1000'}),timeout=3)
        self.assertEqual(caught.exception.code,416);caught.exception.close()
        self.server.allowed.clear()
        with self.assertRaises(HTTPError) as caught:urlopen(self.url+'/',timeout=3)
        self.assertEqual(caught.exception.code,403);caught.exception.close()
    def test_numeric_telemetry_is_recorded_with_receiver_clock(self):
        payload=dict(runId='test',frameRate=60,fullscreen=True,visible=True,paused=False,width=1920,height=1080,droppedDelta=0)
        with self.post(payload) as response:self.assertEqual(response.status,204)
        actual=json.loads((self.root/'host-player-latest.json').read_text())
        self.assertEqual(actual['data'],payload);self.assertGreater(actual['received_monotonic_s'],0)
    def test_bad_payload_cannot_create_readiness(self):
        for payload in ([],dict(runId='test',fullscreen=True,visible=True,paused=False,frameRate=float('nan')),dict(runId='test',fullscreen=True,visible=True,paused=False,private='not-accepted')):
            with self.assertRaises(HTTPError) as caught:self.post(payload)
            self.assertEqual(caught.exception.code,400);caught.exception.close()
        self.assertFalse((self.root/'host-player-latest.json').exists())

if __name__=='__main__':unittest.main()
