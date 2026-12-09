package dev.martucc.raybanclaude

import dev.martucc.raybanclaude.tools.AgentTool
import dev.martucc.raybanclaude.tools.ToolOutput
import dev.martucc.raybanclaude.tools.ok
import dev.martucc.raybanclaude.tools.str
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Il client per server compatibili OpenAI contro un finto server che risponde come Ollama
 * (/v1/chat/completions): testo, strumenti, foto, errori e ripieghi.
 */
class LocalBrainTest {
  private lateinit var server: MockWebServer
  private val requests = mutableListOf<JSONObject>()
  private val headers = mutableListOf<String?>()
  private var handler: (JSONObject, Int) -> MockResponse = { _, _ -> text("hi") }
  private var key: String? = null

  @Before
  fun setUp() {
    server = MockWebServer()
    server.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            if (request.path != "/v1/chat/completions") return MockResponse().setResponseCode(404).setBody("""{"error":"404 page not found"}""")
            val body = JSONObject(request.body.readUtf8())
            synchronized(requests) {
              requests += body
              headers += request.getHeader("Authorization")
            }
            return handler(body, requests.size - 1)
          }
        }
    server.start()
  }

  @After fun tearDown() = server.shutdown()

  private fun brain() =
      LocalBrain(
          config = { LocalBrain.Config(server.url("/v1/").toString(), "gemma4:26b", key) },
          thinking = { "thinking" },
      )

  private fun ok200(message: JSONObject) =
      MockResponse()
          .setHeader("Content-Type", "application/json")
          .setBody(
              JSONObject()
                  .put("id", "chatcmpl-1")
                  .put("object", "chat.completion")
                  .put("model", "gemma4:26b")
                  .put(
                      "choices",
                      JSONArray().put(JSONObject().put("index", 0).put("message", message).put("finish_reason", "stop")),
                  )
                  .toString()
          )

  private fun text(t: String) = ok200(JSONObject().put("role", "assistant").put("content", t))

  /** Come Ollama: arguments e' una stringa JSON. */
  private fun toolCall(name: String, args: String, id: String = "call_abc") =
      ok200(
          JSONObject()
              .put("role", "assistant")
              .put("content", "")
              .put(
                  "tool_calls",
                  JSONArray()
                      .put(
                          JSONObject()
                              .put("id", id)
                              .put("type", "function")
                              .put("function", JSONObject().put("name", name).put("arguments", args))
                      ),
              )
      )

  private fun error(code: Int, msg: String) =
      MockResponse().setResponseCode(code).setBody(JSONObject().put("error", JSONObject().put("message", msg)).toString())

  private val seen = mutableListOf<Map<String, String?>>()
  private val timer =
      AgentTool("timer", "Start a timer", listOf(str("minuti", "Minutes", required = true))) { a ->
        seen += mapOf("minuti" to a.str("minuti"))
        ok("Timer started")
      }
  private val look = AgentTool("guarda", "Look through the glasses") { ToolOutput.Image(byteArrayOf(1, 2, 3), "front camera") }

  private fun ask(b: LocalBrain, q: String, tools: List<AgentTool> = listOf(timer, look)) = runBlocking {
    b.ask("You are a test.", q, tools, {}, 6)
  }

  @Test
  fun plainAnswer_stripsThinking_andSendsSchema() {
    handler = { _, _ -> text("<think>hmm let me see</think>\nHello there!") }
    assertEquals("Hello there!", ask(brain(), "hi"))
    val req = requests.single()
    assertEquals("gemma4:26b", req.getString("model"))
    assertFalse(req.getBoolean("stream"))
    val msgs = req.getJSONArray("messages")
    assertEquals("system", msgs.getJSONObject(0).getString("role"))
    assertEquals("hi", msgs.getJSONObject(1).getString("content"))
    val fn = req.getJSONArray("tools").getJSONObject(0).getJSONObject("function")
    assertEquals("timer", fn.getString("name"))
    assertEquals("object", fn.getJSONObject("parameters").getString("type"))
    assertEquals("minuti", fn.getJSONObject("parameters").getJSONArray("required").getString(0))
    assertNull(headers.single())
  }

  @Test
  fun toolCall_runsTool_andSendsResultBack() {
    handler = { _, i -> if (i == 0) toolCall("timer", """{"minuti":"10"}""") else text("Done, ten minutes.") }
    assertEquals("Done, ten minutes.", ask(brain(), "timer 10 minutes"))
    assertEquals("10", seen.single()["minuti"])
    val msgs = requests[1].getJSONArray("messages")
    val assistant = msgs.getJSONObject(2)
    assertEquals("assistant", assistant.getString("role"))
    assertEquals("timer", assistant.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
    val tool = msgs.getJSONObject(3)
    assertEquals("tool", tool.getString("role"))
    assertEquals("call_abc", tool.getString("tool_call_id"))
    assertEquals("Timer started", tool.getString("content"))
  }

  @Test
  fun toolArgumentsAsObject_alsoWork() {
    handler = { _, i ->
      if (i == 0)
          ok200(
              JSONObject()
                  .put("role", "assistant")
                  .put(
                      "tool_calls",
                      JSONArray()
                          .put(
                              JSONObject()
                                  .put("id", "x")
                                  .put("function", JSONObject().put("name", "timer").put("arguments", JSONObject().put("minuti", 5)))
                          ),
                  )
          )
      else text("ok")
    }
    assertEquals("ok", ask(brain(), "5 min"))
    assertEquals("5", seen.single()["minuti"])
  }

  @Test
  fun serverWithoutTools_fallsBackToChat_andRemembers() {
    // Messaggio reale di Ollama per un modello senza tool calling.
    handler = { body, _ ->
      if (body.has("tools")) error(400, "registry.ollama.ai/library/llama3.2-vision:11b does not support tools") else text("Just chatting.")
    }
    val b = brain()
    assertEquals("Just chatting.", ask(b, "hello"))
    assertTrue(requests[0].has("tools"))
    assertFalse(requests[1].has("tools"))
    requests.clear()
    assertEquals("Just chatting.", ask(b, "again"))
    assertEquals(1, requests.size)
    assertFalse(requests[0].has("tools"))
  }

  @Test
  fun photo_goesAsImageUrlInUserMessage() {
    handler = { _, i -> if (i == 0) toolCall("guarda", "{}") else text("A cat.") }
    assertEquals("A cat.", ask(brain(), "what is this?"))
    val msgs = requests[1].getJSONArray("messages")
    val toolMsg = msgs.getJSONObject(3)
    assertEquals("tool", toolMsg.getString("role"))
    assertTrue(toolMsg.getString("content").contains("front camera"))
    val user = msgs.getJSONObject(4)
    assertEquals("user", user.getString("role"))
    val url = user.getJSONArray("content").getJSONObject(1).getJSONObject("image_url").getString("url")
    assertEquals("data:image/jpeg;base64,AQID", url)
  }

  @Test
  fun modelWithoutVision_getsTextNoteInstead() {
    handler = { body, i ->
      val hasImage = body.toString().contains("image_url")
      when {
        i == 0 -> toolCall("guarda", "{}")
        hasImage -> error(400, "model does not support image input")
        else -> text("I can't see with this model.")
      }
    }
    val b = brain()
    assertEquals("I can't see with this model.", ask(b, "what is this?"))
    assertFalse(requests.last().toString().contains("image_url"))
    assertTrue(requests.last().toString().contains("cannot see images"))
    // La volta dopo non prova nemmeno a mandare la foto.
    requests.clear()
    handler = { _, i -> if (i == 0) toolCall("guarda", "{}") else text("Still blind.") }
    assertEquals("Still blind.", ask(b, "and now?"))
    assertFalse(requests.toString().contains("image_url"))
  }

  @Test
  fun apiKey_isSentAsBearer() {
    key = "sk-local"
    handler = { _, _ -> text("ok") }
    ask(brain(), "hi")
    assertEquals("Bearer sk-local", headers.single())
  }

  @Test
  fun unknownModel_throws404() {
    handler = { _, _ -> error(404, "model \"gemma4:26b\" not found, try pulling it first") }
    try {
      ask(brain(), "hi")
      fail("expected error")
    } catch (e: LocalLlmException) {
      assertEquals(404, e.status)
    }
  }

  @Test
  fun quick_hasNoTools() {
    handler = { _, _ -> text("Ciao") }
    assertEquals("Ciao", brain().quick("sys", "hi", 50))
    assertFalse(requests.single().has("tools"))
    assertEquals(50, requests.single().getInt("max_tokens"))
  }

  @Test
  fun conversationKeepsHistory() {
    handler = { _, _ -> text("ok") }
    val b = brain()
    ask(b, "one")
    ask(b, "two")
    // system + one + answer + two
    assertEquals(4, requests[1].getJSONArray("messages").length())
    b.reset()
    ask(b, "three")
    assertEquals(2, requests[2].getJSONArray("messages").length())
  }
}
