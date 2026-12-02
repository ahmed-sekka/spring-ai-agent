import asyncio
import sys
import uuid

from a2a.client import ClientConfig, create_client
from a2a.types import CancelTaskRequest, Message, Part, Role, SendMessageRequest, TaskState


def texts(parts) -> str:
    return "".join(part.text for part in parts)


def message(text: str, context_id: str, task_id: str = "") -> Message:
    return Message(role=Role.ROLE_USER, message_id=str(uuid.uuid4()), context_id=context_id, task_id=task_id,
                   parts=[Part(text=text)])


def task_id_of(response) -> str:
    for kind in ("task", "status_update", "artifact_update"):
        if response.HasField(kind):
            return getattr(response, kind).id if kind == "task" else getattr(response, kind).task_id
    return ""


async def ask(client, prompts: list) -> None:
    # All the prompts are sent in the same context, as the messages of one session
    # (a new one per run, as a model keeps the sessions it has seen)
    context_id = str(uuid.uuid4())
    for prompt in prompts:
        answer = ""
        async for response in client.send_message(SendMessageRequest(message=message(prompt, context_id))):
            if response.HasField("artifact_update"):
                answer += texts(response.artifact_update.artifact.parts)
            elif response.HasField("task") and not answer:
                answer = "".join(texts(artifact.parts) for artifact in response.task.artifacts)
        print("ANSWER:", answer)


async def resume(client, text: str, answer: str) -> None:
    """Sends text, which interrupts the task with a question, then resumes it with the answer."""
    context_id = str(uuid.uuid4())
    task_id = ""
    question = ""
    stream = client.send_message(SendMessageRequest(message=message(text, context_id)))
    async for response in stream:
        task_id = task_id_of(response) or task_id
        if response.HasField("status_update") and response.status_update.status.state == TaskState.TASK_STATE_INPUT_REQUIRED:
            question = texts(response.status_update.status.message.parts)
            # The task waits for the answer. The 1.0 spec only requires the stream to close on
            # a terminal state: the Java SDK keeps it open for an interrupted task, the Python
            # SDK closes it. So do not wait for the end of the stream.
            break
    await stream.aclose()
    print("QUESTION:", question)
    final = ""
    async for response in client.send_message(SendMessageRequest(message=message(answer, context_id, task_id))):
        if response.HasField("artifact_update"):
            final += texts(response.artifact_update.artifact.parts)
        elif response.HasField("task") and not final:
            final = "".join(texts(artifact.parts) for artifact in response.task.artifacts)
    print("ANSWER:", final)


async def cancel(client, text: str) -> None:
    """Sends text, which keeps the task running, and cancels the task as soon as it is known."""
    context_id = str(uuid.uuid4())
    stream = client.send_message(SendMessageRequest(message=message(text, context_id)))
    async for response in stream:
        task_id = task_id_of(response)
        if task_id:
            task = await client.cancel_task(CancelTaskRequest(id=task_id))
            print("CANCELED:", TaskState.Name(task.status.state))
            break
    await stream.aclose()


async def main(url: str, scenario: str, args: list) -> None:
    # Streaming, as a model may need longer than a blocking call of the server waits
    client = await create_client(url, ClientConfig(streaming=True))
    if scenario == "ask":
        await ask(client, args)
    elif scenario == "resume":
        await resume(client, args[0], args[1])
    elif scenario == "cancel":
        await cancel(client, args[0])


asyncio.run(main(sys.argv[1], sys.argv[2], sys.argv[3:]))
