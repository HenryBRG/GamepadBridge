"""Gamepad Bridge - receptor para PC (Windows).
Recebe os dados do controle enviados pelo celular (UDP) e cria um
controle Xbox 360 virtual no Windows via ViGEmBus (vgamepad)."""
import socket
import struct
import threading
import time
import tkinter as tk

PORT = 26760
FMT = "<2sBHBBhhhh"          # magic, flags, botoes, LT, RT, LX, LY, RX, RY
SIZE = struct.calcsize(FMT)  # 15 bytes

state = {"last": 0.0, "pad": False, "error": "", "phone": ""}


def local_ip():
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return "desconhecido"


def worker():
    try:
        import vgamepad as vg
    except Exception as e:
        state["error"] = "vgamepad/ViGEmBus nao encontrado: %s" % e
        return
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        sock.bind(("0.0.0.0", PORT))
    except OSError:
        state["error"] = "Porta %d em uso (ja tem outro Gamepad Bridge aberto?)" % PORT
        return
    sock.settimeout(0.5)

    pad = None
    last_vals = None
    last_ack = 0.0
    while True:
        try:
            data, addr = sock.recvfrom(64)
        except socket.timeout:
            data = None
        except OSError:
            continue
        now = time.time()

        if data is None:
            if pad is not None and now - state["last"] > 3:
                pad = None  # desconecta o controle virtual
                state["pad"] = False
            continue
        if len(data) < SIZE or data[:2] != b"GP":
            continue

        flags, btn, lt, rt, lx, ly, rx, ry = struct.unpack(FMT, data[:SIZE])[1:]
        state["last"] = now
        state["phone"] = addr[0]
        if now - last_ack > 1.0:  # avisa o celular que o PC esta ouvindo
            try:
                sock.sendto(b"OK", addr)
            except OSError:
                pass
            last_ack = now

        if flags & 1:
            try:
                if pad is None:
                    pad = vg.VX360Gamepad()
                    last_vals = None
                vals = (btn, lt, rt, lx, ly, rx, ry)
                if vals != last_vals:
                    r = pad.report
                    r.wButtons = btn
                    r.bLeftTrigger = lt
                    r.bRightTrigger = rt
                    r.sThumbLX, r.sThumbLY = lx, ly
                    r.sThumbRX, r.sThumbRY = rx, ry
                    pad.update()
                    last_vals = vals
                state["pad"] = True
            except Exception as e:
                state["error"] = "Erro no controle virtual: %s" % e
        else:
            if pad is not None:
                pad = None
            state["pad"] = False


def main():
    threading.Thread(target=worker, daemon=True).start()
    root = tk.Tk()
    root.title("Gamepad Bridge")
    root.geometry("380x230")
    root.configure(bg="#121212")
    l1 = tk.Label(root, font=("Segoe UI", 16, "bold"), bg="#121212")
    l2 = tk.Label(root, font=("Segoe UI", 16, "bold"), bg="#121212")
    l3 = tk.Label(root, font=("Segoe UI", 9), fg="#aaaaaa", bg="#121212",
                  wraplength=350, justify="center")
    l1.pack(pady=(25, 5))
    l2.pack(pady=5)
    l3.pack(pady=15)
    ip = local_ip()

    def refresh():
        phone_ok = time.time() - state["last"] < 2
        if phone_ok:
            l1.config(text="Celular conectado", fg="#4cd964")
        else:
            l1.config(text="Aguardando celular...", fg="#ffa500")
        if phone_ok and state["pad"]:
            l2.config(text="Controle conectado", fg="#4cd964")
        else:
            l2.config(text="Sem controle", fg="#888888")
        txt = "IP deste PC: %s   |   Porta UDP: %d" % (ip, PORT)
        if state["error"]:
            txt = state["error"]
        l3.config(text=txt)
        root.after(300, refresh)

    refresh()
    root.mainloop()


if __name__ == "__main__":
    main()
