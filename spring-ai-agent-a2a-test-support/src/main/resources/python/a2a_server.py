import asyncio
import re

import uvicorn
from starlette.applications import Starlette

from a2a.server.agent_execution import AgentExecutor, RequestContext
from a2a.server.events import EventQueue
from a2a.server.request_handlers import DefaultRequestHandler
from a2a.server.routes import create_agent_card_routes, create_jsonrpc_routes
from a2a.server.tasks import InMemoryTaskStore, TaskUpdater
from a2a.types import AgentCapabilities, AgentCard, AgentInterface, Part, Task, TaskState, TaskStatus

PORT = 9999


memory = {}
# The name of the people being asked for their age, by task, and the cancelled tasks
asked = {}
cancelled = []


def answer(context_id: str, text: str) -> str:
    """Deterministic answers, remembering a value by context."""
    if text.startswith("remember "):
        memory[context_id] = text[len("remember "):]
        return "OK"
    if text == "recall":
        return memory.get(context_id, "nothing")
    match = re.fullmatch(r"what is (\d+) \+ (\d+)\?", text)
    if match:
        return str(int(match.group(1)) + int(match.group(2)))
    return "Hello, " + text


class TestExecutor(AgentExecutor):
    async def execute(self, context: RequestContext, event_queue: EventQueue) -> None:
        updater = TaskUpdater(event_queue, context.task_id, context.context_id)
        text = context.get_user_input()
        if context.current_task is None:
            status = TaskStatus(state=TaskState.TASK_STATE_SUBMITTED)
            await event_queue.enqueue_event(Task(id=context.task_id, context_id=context.context_id, status=status))
        await updater.start_work()
        if context.current_task is None and text.startswith("birthday "):
            # Interrupts the run, which is resumed by the next message of the task
            name = text[len("birthday "):]
            asked[context.task_id] = name
            await updater.requires_input(updater.new_agent_message([Part(text="How old is " + name + " turning?")]))
            return
        if context.task_id in asked:
            await updater.add_artifact([Part(text=asked.pop(context.task_id) + " is " + text)])
        elif text == "wait":
            # Until the task is cancelled
            await asyncio.sleep(60)
            return
        elif text == "cancelled":
            await updater.add_artifact([Part(text=str(len(cancelled)))])
        else:
            await updater.add_artifact([Part(text=answer(context.context_id, text))])
        await updater.complete()

    async def cancel(self, context: RequestContext, event_queue: EventQueue) -> None:
        cancelled.append(context.task_id)
        await TaskUpdater(event_queue, context.task_id, context.context_id).cancel()


card = AgentCard(
    name="Test agent",
    description="Deterministic agent for the A2A tests",
    version="1.0.0",
    capabilities=AgentCapabilities(streaming=True),
    default_input_modes=["text/plain"],
    default_output_modes=["text/plain"],
    supported_interfaces=[
        AgentInterface(url=f"http://localhost:{PORT}/", protocol_binding="JSONRPC", protocol_version="1.0")
    ],
)
handler = DefaultRequestHandler(TestExecutor(), InMemoryTaskStore(), card)
app = Starlette(routes=create_agent_card_routes(card) + create_jsonrpc_routes(handler, "/"))

if __name__ == "__main__":
    uvicorn.run(app, host="0.0.0.0", port=PORT)
