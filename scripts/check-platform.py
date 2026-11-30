#!/usr/bin/env python3
"""Test d'intégration isolé : Config, Eureka, Gateway et un client Spring Boot.
Construit avec `mvn verify` au préalable. Ne nécessite pas Docker.
Les processus créés ici sont arrêtés, leurs journaux restent sous target/.
"""
import json
import os
from pathlib import Path
import socket
import subprocess
import tempfile
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parent.parent


def request(url, method='GET', data=None):
    payload = json.dumps(data).encode() if data is not None else None
    req = Request(url, data=payload, method=method,
                  headers={'Accept': 'application/json', 'Content-Type': 'application/json'})
    try:
        with urlopen(req, timeout=4) as response:
            return response.status, response.read().decode()
    except HTTPError as error:
        return error.code, error.read().decode()


def free_port():
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', 0))
        return sock.getsockname()[1]


def main():
    (ROOT / 'target').mkdir(exist_ok=True)
    logs = Path(tempfile.mkdtemp(prefix='step3-', dir=ROOT / 'target'))
    processes, files = [], []
    ports = set()
    while len(ports) < 4:
        ports.add(free_port())
    config_port, discovery_port, gateway_port, customer_port = sorted(ports)
    config_url = f'http://127.0.0.1:{config_port}'
    discovery_url = f'http://127.0.0.1:{discovery_port}'
    gateway_url = f'http://127.0.0.1:{gateway_port}'
    env = os.environ | {'CONFIG_SERVER_URL': config_url, 'EUREKA_URL': discovery_url + '/eureka/',
                        'CONFIG_REPO_LOCATION': (ROOT / 'config-repo').as_uri() + '/',
                        'SERVICE_IP': '127.0.0.1', 'SERVER_ADDRESS': '127.0.0.1'}
    # Stabiliser le profil de ce contrôle sans modifier l'environnement de l'utilisateur.
    env['SPRING_PROFILES_ACTIVE'] = 'native'

    class Probe(BaseHTTPRequestHandler):
        def do_GET(self):
            body = json.dumps({'service': 'inventory-query-probe', 'path': self.path}).encode()
            self.send_response(200)
            self.send_header('Content-Type', 'application/json')
            self.send_header('Content-Length', str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def log_message(self, *_):
            pass

    probe = ThreadingHTTPServer(('127.0.0.1', 0), Probe)
    worker = threading.Thread(target=probe.serve_forever, daemon=True)
    worker.start()

    def wait_for(label, predicate, timeout=150):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            for name, process in processes:
                if process.poll() is not None:
                    raise RuntimeError(f'{name} arrêté : consulter {logs / (name + ".log")}')
            try:
                if predicate():
                    print(f'OK — {label}', flush=True)
                    return
            except (URLError, TimeoutError, ConnectionError, json.JSONDecodeError):
                pass
            time.sleep(1)
        raise RuntimeError(f'Délai dépassé : {label}. Journaux : {logs}')

    def start(module, port, *args):
        jar = ROOT / module / 'target' / f'{module}-0.0.1-SNAPSHOT.jar'
        if not jar.is_file():
            raise RuntimeError(f'{jar} absent : lancer mvn verify.')
        output = (logs / f'{module}.log').open('w')
        files.append(output)
        cmd = ['java', '-Xms32m', '-Xmx192m', '-XX:ActiveProcessorCount=2', '-jar', str(jar),
               f'--server.port={port}', *args]
        processes.append((module, subprocess.Popen(cmd, cwd=ROOT, env=env, stdout=output,
                                                   stderr=subprocess.STDOUT)))
        wait_for(module + ' UP', lambda: request(f'http://127.0.0.1:{port}/actuator/health')[0] == 200)

    try:
        start('config-service', config_port)
        status, body = request(config_url + '/inventory-command-service/default')
        assert status == 200 and 'local-config-repo' in body and 'platform.responsibility' in body
        print('OK — configuration commune et configuration du client servies', flush=True)
        start('discovery-service', discovery_port, '--eureka.server.use-read-only-response-cache=false')
        start('inventory-command-service', customer_port,
              '--eureka.client.initial-instance-info-replication-interval-seconds=1')
        wait_for('client Spring Boot enregistré dans Eureka',
                 lambda: request(discovery_url + '/eureka/apps/INVENTORY-COMMAND-SERVICE')[0] == 200)
        assert 'Located environment' in (logs / 'inventory-command-service.log').read_text()
        print('OK — import de configuration distant effectué par le client', flush=True)
        probe_port = probe.server_address[1]
        instance = {'instanceId': 'step3-inventory-probe', 'hostName': '127.0.0.1',
                    'app': 'INVENTORY-QUERY-SERVICE', 'ipAddr': '127.0.0.1', 'status': 'UP',
                    'port': {'$': probe_port, '@enabled': 'true'},
                    'vipAddress': 'inventory-query-service',
                    'dataCenterInfo': {'@class': 'com.netflix.appinfo.InstanceInfo$DefaultDataCenterInfo',
                                       'name': 'MyOwn'},
                    'leaseInfo': {'renewalIntervalInSecs': 30, 'durationInSecs': 300}}
        status, body = request(discovery_url + '/eureka/apps/INVENTORY-QUERY-SERVICE', 'POST',
                               {'instance': instance})
        assert status == 204, (status, body)
        start('gateway-service', gateway_port)
        wait_for('Gateway → Eureka → backend HTTP de contrôle',
                 lambda: request(gateway_url + '/api/products?source=step3') ==
                 (200, json.dumps({'service': 'inventory-query-probe', 'path': '/api/products?source=step3'})))
        assert request(gateway_url + '/api/orders')[0] == 503
        assert request(gateway_url + '/eureka/apps')[0] == 404
        print('OK — service absent : 503 ; aucune route publique vers Eureka', flush=True)
        print(f'Plateforme validée. Journaux : {logs}', flush=True)
    finally:
        # Arrêter les clients avant Eureka pour permettre leur désenregistrement.
        for _, process in reversed(processes):
            if process.poll() is None:
                process.terminate()
            try:
                process.wait(timeout=15)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()
        for output in files:
            output.close()
        probe.shutdown()
        probe.server_close()


if __name__ == '__main__':
    main()
