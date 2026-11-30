"""Runs the cells of a .src file against a Jupyter kernel and prints everything, including the full exception.

Usage: python run_nb.py <file.src> [kernel]
"""
import queue
import sys

from jupyter_client.manager import start_new_kernel

CELL_SEPARATOR = "\n%%%\n"


def dump_outputs(msg):
    content = msg.get("content", {})
    kind = msg.get("msg_type")
    if kind == "stream":
        print(f"--- {content['name']} ---")
        print(content.get("text", "").rstrip())
    elif kind == "execute_result":
        print("--- result ---")
        print(content.get("data", {}).get("text/plain", ""))
    elif kind == "display_data":
        print("--- display ---")
        print(content.get("data", {}).get("text/plain", "")[:400])
    elif kind == "error":
        print(f"--- ERROR {content.get('ename')}: {content.get('evalue')} ---")
        print("\n".join(content.get("traceback", []))[:3000])


def main():
    with open(sys.argv[1], encoding="utf-8") as handle:
        source = handle.read()
    kernel = sys.argv[2] if len(sys.argv) > 2 else "java-carla"
    blocks = [b for b in source.split(CELL_SEPARATOR) if b.strip()]

    manager, client = start_new_kernel(kernel_name=kernel)
    try:
        for index, block in enumerate(blocks):
            if block.strip().startswith("#MD"):
                continue
            print(f"\n=================== cell {index}")
            msg_id = client.execute(block.strip("\n"))
            # waits for the execute_reply on the shell channel
            while True:
                reply = client.get_shell_msg(timeout=120)
                if reply.get("parent_header", {}).get("msg_id") == msg_id:
                    break
            # now drains what the kernel sent on iopub
            failed = False
            while True:
                try:
                    msg = client.get_iopub_msg(timeout=2)
                except queue.Empty:
                    break
                kind = msg["msg_type"]
                if kind in ("stream", "execute_result", "display_data", "error"):
                    dump_outputs(msg)
                    if kind == "error":
                        failed = True
            if failed:
                return 2
    finally:
        client.stop_channels()
        manager.shutdown_kernel(now=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
