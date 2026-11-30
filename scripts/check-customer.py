#!/usr/bin/env python3
"""Test Customer : API Command/Query, Axon Server et MySQL réels.
Construit avec `mvn verify` au préalable. Nécessite MySQL et Axon Server démarrés via Docker Compose.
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
    logs = Path(tempfile.mkdtemp(prefix='step4-', dir=ROOT / 'target'))
    processes, files = [], []
    ports = set()
    while len(ports) < 5:
        ports.add(free_port())
    config_port, discovery_port, gateway_port, customer_port, command_port = sorted(ports)
    config_url = f'http://127.0.0.1:{config_port}'
    discovery_url = f'http://127.0.0.1:{discovery_port}'
    gateway_url = f'http://127.0.0.1:{gateway_port}'
    env = os.environ | {'CONFIG_SERVER_URL': config_url, 'EUREKA_URL': discovery_url + '/eureka/',
                        'CONFIG_REPO_LOCATION': (ROOT / 'config-repo').as_uri() + '/',
                        'SERVICE_IP': '127.0.0.1', 'SERVER_ADDRESS': '127.0.0.1'}
    # Stabiliser le profil de ce contrôle sans modifier l'environnement de l'utilisateur.
    env['SPRING_PROFILES_ACTIVE'] = 'native'
    for line in (ROOT / '.env').read_text().splitlines():
        if line and not line.startswith('#'):
            key, _, value = line.partition('=')
            env[key] = value


    def wait_for(label, predicate, timeout=240):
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
        status, body = request(config_url + '/customer-query-service/default')
        assert status == 200 and 'local-config-repo' in body and 'platform.responsibility' in body
        print('OK — configuration commune et configuration Query servies', flush=True)
        start('discovery-service', discovery_port, '--eureka.server.use-read-only-response-cache=false')
        start('customer-command-service', command_port,
              '--eureka.client.initial-instance-info-replication-interval-seconds=1')
        start('customer-query-service', customer_port,
              '--eureka.client.initial-instance-info-replication-interval-seconds=1')
        for service in ['CUSTOMER-COMMAND-SERVICE', 'CUSTOMER-QUERY-SERVICE']:
            wait_for(service + ' enregistré',
                     lambda service=service: request(discovery_url + '/eureka/apps/' + service)[0] == 200)
        start('gateway-service', gateway_port)
        wait_for('route Query disponible', lambda: request(gateway_url + '/api/customers?size=1')[0] == 200)
        data = {'name': 'Client validation', 'address': 'Mohammedia',
                'email': 'validation@example.com', 'phone': '0600000000'}
        status, body = request(gateway_url + '/api/customers', 'POST', data)
        assert status == 201, (status, body)
        customer_id = json.loads(body)['id']
        url = gateway_url + '/api/customers/' + customer_id
        wait_for('événement CustomerCreated projeté dans MySQL',
                 lambda: request(url)[0] == 200 and json.loads(request(url)[1])['name'] == data['name'])
        data['name'] = 'Client modifié'
        status, body = request(url, 'PUT', data)
        assert status == 200, (status, body)
        wait_for('événement CustomerUpdated projeté dans MySQL',
                 lambda: json.loads(request(url)[1]).get('name') == data['name'])
        assert request(gateway_url + '/api/customers', 'POST', data | {'email': 'invalide'})[0] == 400
        status, body = request(gateway_url + '/api/customers/00000000-0000-0000-0000-000000000001', 'PUT', data)
        assert status == 404, (status, body)
        assert request(gateway_url + '/api/customers?size=101')[0] == 400
        # Redémarrer Command : l'agrégat doit être reconstruit depuis Axon Server.
        name, process = next(item for item in processes if item[0] == 'customer-command-service')
        process.terminate()
        process.wait(timeout=25)
        processes.remove((name, process))
        start(name, command_port, '--eureka.client.initial-instance-info-replication-interval-seconds=1')
        data['name'] = 'Client après redémarrage'
        wait_for('agrégat rechargé depuis les événements',
                 lambda: request(url, 'PUT', data)[0] == 200)
        wait_for('projection actualisée après redémarrage',
                 lambda: json.loads(request(url)[1]).get('name') == data['name'])
        print('OK — création, modification, pagination, refus 400/404 et Event Sourcing', flush=True)
        print(f'Client de validation conservé : {customer_id}', flush=True)
        print(f'Customer-Service validé. Journaux : {logs}', flush=True)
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


if __name__ == '__main__':
    main()
