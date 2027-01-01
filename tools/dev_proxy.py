"""Local split-upstream HTTP proxy for device debugging only.

The Android debug build can be pointed at this proxy with -PdebugProxyPort=18888:
    python tools/dev_proxy.py --default-upstream 127.0.0.1:59097 --novelia-upstream 127.0.0.1:10808
    adb reverse tcp:18888 tcp:18888
    ./gradlew :app:assembleDebug -PdebugProxyPort=18888

ESJ and Wenku8 traffic uses --default-upstream; Novelia / XKVI mirrors use --novelia-upstream.
This file is a development aid; release builds never configure a proxy.
"""
import argparse
import socket
import socketserver
import threading
import urllib.parse


def host_port(value: str):
    host, _, port = value.rpartition(":")
    if not host:
        host, port = "127.0.0.1", value
    return host, int(port)


parser = argparse.ArgumentParser(description="TriReader split-upstream dev proxy")
parser.add_argument("--listen", default="127.0.0.1:18888")
parser.add_argument("--default-upstream", default="127.0.0.1:7890")
parser.add_argument("--novelia-upstream", default="127.0.0.1:7890")
args = parser.parse_args()

LISTEN = host_port(args.listen)
UP_DEFAULT = host_port(args.default_upstream)
UP_NOVELIA = host_port(args.novelia_upstream)


def choose_upstream(host: str):
    h = (host or "").lower()
    if "novelia.cc" in h or "xkvi.top" in h:
        return UP_NOVELIA
    return UP_DEFAULT


def recv_headers(sock: socket.socket) -> bytes:
    data = b""
    while b"\r\n\r\n" not in data and len(data) < 131072:
        chunk = sock.recv(8192)
        if not chunk:
            break
        data += chunk
    return data


def tunnel(a: socket.socket, b: socket.socket):
    def pipe(src, dst):
        try:
            while True:
                data = src.recv(65536)
                if not data:
                    break
                dst.sendall(data)
        except Exception:
            pass
        finally:
            try:
                dst.shutdown(socket.SHUT_WR)
            except Exception:
                pass

    thread = threading.Thread(target=pipe, args=(b, a), daemon=True)
    thread.start()
    pipe(a, b)
    thread.join()


class Handler(socketserver.BaseRequestHandler):
    def handle(self):
        client = self.request
        client.settimeout(60)
        data = recv_headers(client)
        if not data:
            return
        head, _, rest = data.partition(b"\r\n\r\n")
        lines = head.split(b"\r\n")
        try:
            method, target, _ = lines[0].decode("latin1").split(" ", 2)
        except Exception:
            return
        try:
            if method.upper() == "CONNECT":
                host, _, port_s = target.rpartition(":")
                if not host:
                    host, port = target, 443
                else:
                    port = int(port_s or "443")
                upstream = socket.create_connection(choose_upstream(host), timeout=20)
                upstream.sendall(f"CONNECT {host}:{port} HTTP/1.1\r\nHost: {host}:{port}\r\n\r\n".encode())
                resp = recv_headers(upstream)
                first = resp.split(b"\r\n", 1)[0] if resp else b""
                print(f"CONNECT {host}:{port} -> {first.decode('latin1')}", flush=True)
                if b" 200" not in first:
                    client.sendall(b"HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n")
                    upstream.close()
                    return
                client.sendall(b"HTTP/1.1 200 Connection Established\r\n\r\n")
                if rest:
                    upstream.sendall(rest)
            else:
                parsed = urllib.parse.urlsplit(target)
                host = parsed.hostname
                if not host:
                    for line in lines[1:]:
                        if line.lower().startswith(b"host:"):
                            host = line.split(b":", 1)[1].strip().decode("latin1").split(":")[0]
                            break
                upstream = socket.create_connection(choose_upstream(host), timeout=20)
                print(f"{method} {host} -> upstream", flush=True)
                upstream.sendall(data)
            client.settimeout(None)
            upstream.settimeout(None)
            tunnel(client, upstream)
        except Exception as exc:
            print(f"ERR {method} {target}: {exc}", flush=True)
            try:
                client.sendall(b"HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n")
            except Exception:
                pass


class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True


if __name__ == "__main__":
    with Server(LISTEN, Handler) as server:
        print("dev proxy listening on", LISTEN, "default:", UP_DEFAULT, "novelia:", UP_NOVELIA, flush=True)
        server.serve_forever()
