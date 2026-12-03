package com.example.recycleguide

import android.content.ContentResolver
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.roundToInt

private const val CHAT_URL = "http://192.168.22.181:8000/api/chat"

private const val MAX_IMAGE_BYTES = 10 * 1024 * 1024

class AiFragment : Fragment(R.layout.fragment_ai) {

    private val chatState: AiChatViewModel by lazy {
        ViewModelProvider(requireActivity())[AiChatViewModel::class.java]
    }

    private val photoPicker = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            chatState.selectedPhoto = uri
            view?.let { updatePhotoPreview(it) }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val attachButton = view.findViewById<View>(R.id.btn_attach_photo)
        val removeButton = view.findViewById<View>(R.id.btn_remove_photo)
        val sendButton = view.findViewById<TextView>(R.id.btn_send)
        val messageInput = view.findViewById<EditText>(R.id.edit_message)
        val chatMessages = view.findViewById<LinearLayout>(R.id.chat_messages)
        val chatScroll = view.findViewById<ScrollView>(R.id.chat_scroll)

        updatePhotoPreview(view)

        attachButton.setOnClickListener {
            photoPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }

        removeButton.setOnClickListener {
            chatState.selectedPhoto = null
            updatePhotoPreview(view)
        }

        sendButton.setOnClickListener {
            val question = messageInput.text.toString().trim()
            val photo = chatState.selectedPhoto

            if (question.isEmpty() && photo == null) {
                Toast.makeText(
                    requireContext(),
                    "사진을 첨부하거나 질문을 입력해 주세요.",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            chatState.send(
                requireContext().applicationContext.contentResolver,
                question,
                photo
            )

            messageInput.text.clear()
            updatePhotoPreview(view)
        }

        // XML에 있던 첫 안내 말풍선은 그대로 두고, 새 메시지만 추가합니다.
        var shownCount = 0

        chatState.ui.observe(viewLifecycleOwner) { state ->
            sendButton.isEnabled = !state.isSending
            sendButton.text = if (state.isSending) "대기" else "전송"

            val newMessages = state.messages.drop(shownCount)
            newMessages.forEach { addBubble(chatMessages, it) }
            shownCount = state.messages.size

            if (newMessages.isNotEmpty()) {
                chatScroll.post {
                    chatScroll.smoothScrollTo(0, chatMessages.bottom)
                }
            }
        }
    }

    private fun updatePhotoPreview(root: View) {
        val preview = root.findViewById<View>(R.id.attachment_preview)
        val image = root.findViewById<ImageView>(R.id.attachment_image)
        val photo = chatState.selectedPhoto

        image.setImageURI(photo)
        preview.visibility = if (photo == null) View.GONE else View.VISIBLE
    }

    private fun addBubble(container: LinearLayout, message: AiChatMessage) {
        val isUser = message.kind == ChatMessageKind.USER

        val bubble = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                gravity = if (isUser) Gravity.END else Gravity.START
                topMargin = dp(10)
                if (isUser) marginStart = dp(32) else marginEnd = dp(32)
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                val color = when (message.kind) {
                    ChatMessageKind.USER -> "#D9F0E2"
                    ChatMessageKind.AI -> "#FFFFFF"
                    ChatMessageKind.ERROR -> "#FFF1E5"
                }
                setColor(Color.parseColor(color))
                cornerRadius = dp(16).toFloat()
            }
        }

        message.photoUri?.let { uri ->
            val photoView = ImageView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
                adjustViewBounds = true
                maxWidth = dp(240)
                maxHeight = dp(300)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "내가 첨부한 사진"
                setImageURI(uri)
            }
            bubble.addView(photoView)
        }

        if (message.text.isNotEmpty()) {
            val textView = TextView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    if (message.photoUri != null) topMargin = dp(8)
                }
                text = message.text
                textSize = 15f
                maxWidth = dp(260)
                setTextColor(Color.parseColor("#18372B"))
            }
            bubble.addView(textView)
        }

        container.addView(bubble)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}

enum class ChatMessageKind { USER, AI, ERROR }

data class AiChatMessage(
    val text: String,
    val photoUri: Uri? = null,
    val kind: ChatMessageKind = ChatMessageKind.USER
)

data class AiChatUiState(
    val messages: List<AiChatMessage> = emptyList(),
    val isSending: Boolean = false
)

class AiChatViewModel : ViewModel() {

    private val worker = Executors.newSingleThreadExecutor()
    private val _ui = MutableLiveData(AiChatUiState())
    val ui: LiveData<AiChatUiState> = _ui

    var selectedPhoto: Uri? = null

    fun send(resolver: ContentResolver, question: String, photo: Uri?) {
        val current = _ui.value ?: AiChatUiState()
        if (current.isSending || (question.isBlank() && photo == null)) return

        val messages = current.messages + AiChatMessage(question, photo)
        selectedPhoto = null
        _ui.value = AiChatUiState(messages, isSending = true)

        // 사진 파일 읽기와 서버 통신은 화면을 그리는 스레드 밖에서 합니다.
        worker.execute {
            val reply = try {
                AiChatMessage(
                    text = requestChat(resolver, question, photo),
                    kind = ChatMessageKind.AI
                )
            } catch (e: ChatRequestException) {
                errorMessage(e.message ?: "서버 요청에 실패했어요.")
            } catch (e: JSONException) {
                errorMessage("서버 응답을 읽을 수 없어요.")
            } catch (e: SecurityException) {
                errorMessage("사진이나 네트워크에 접근할 수 없어요.")
            } catch (e: IOException) {
                errorMessage("서버에 연결하지 못했거나 응답 시간이 초과됐어요.")
            }

            _ui.postValue(AiChatUiState(messages + reply))
        }
    }

    private fun errorMessage(message: String) =
        AiChatMessage("전송 실패: $message", kind = ChatMessageKind.ERROR)

    override fun onCleared() {
        worker.shutdownNow()
        super.onCleared()
    }
}

private class ChatRequestException(message: String) : Exception(message)

private fun requestChat(
    resolver: ContentResolver,
    question: String,
    photo: Uri?
): String {
    val boundary = UUID.randomUUID().toString()

    val questionPart = if (question.isBlank()) {
        byteArrayOf()
    } else {
        ("--$boundary\r\n" +
                "Content-Disposition: form-data; name=\"question\"\r\n" +
                "Content-Type: text/plain; charset=UTF-8\r\n\r\n" +
                "$question\r\n").toByteArray(Charsets.UTF_8)
    }

    var imageHeader = byteArrayOf()
    var imageBytes = byteArrayOf()
    val lineBreak = "\r\n".toByteArray(Charsets.UTF_8)

    if (photo != null) {
        val mimeType = resolver.getType(photo)
        val extension = when (mimeType) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> throw ChatRequestException("JPG, PNG, WebP 사진만 보낼 수 있어요.")
        }

        imageBytes = readImage(resolver, photo)

        imageHeader = (
                "--$boundary\r\n" +
                        "Content-Disposition: form-data; name=\"image\"; " +
                        "filename=\"photo.$extension\"\r\n" +
                        "Content-Type: $mimeType\r\n\r\n"
                ).toByteArray(Charsets.UTF_8)
    }

    val closing = "--$boundary--\r\n".toByteArray(Charsets.UTF_8)

    val connection = URL(CHAT_URL).openConnection() as HttpURLConnection

    try {
        connection.requestMethod = "POST"
        connection.connectTimeout = 10_000
        connection.readTimeout = 60_000
        connection.doOutput = true
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty(
            "Content-Type",
            "multipart/form-data; boundary=$boundary"
        )

        val imagePartSize = if (photo == null) {
            0
        } else {
            imageHeader.size + imageBytes.size + lineBreak.size
        }

        connection.setFixedLengthStreamingMode(
            questionPart.size + imagePartSize + closing.size
        )

        connection.outputStream.use { output ->
            output.write(questionPart)
            if (photo != null) {
                output.write(imageHeader)
                output.write(imageBytes)
                output.write(lineBreak)
            }
            output.write(closing)
        }

        when (val status = connection.responseCode) {
            200 -> {
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use {
                    it.readText()
                }
                val answer = (JSONObject(body).opt("answer") as? String)?.trim()

                if (answer.isNullOrEmpty()) {
                    throw ChatRequestException("서버가 빈 답변을 보냈어요.")
                }

                return answer
            }
            400 -> throw ChatRequestException("질문이나 사진을 확인해 주세요.")
            413 -> throw ChatRequestException("사진은 10MiB 이하여야 해요.")
            415 -> throw ChatRequestException("JPG, PNG, WebP 사진만 보낼 수 있어요.")
            502, 503 -> throw ChatRequestException("AI 서비스에 문제가 있어요. 잠시 뒤 다시 보내 주세요.")
            else -> throw ChatRequestException("서버 요청에 실패했어요. (HTTP $status)")
        }
    } finally {
        connection.disconnect()
    }
}

private fun readImage(resolver: ContentResolver, uri: Uri): ByteArray {
    val input = resolver.openInputStream(uri)
        ?: throw ChatRequestException("선택한 사진을 열 수 없어요.")

    return input.use { stream ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)

        while (true) {
            val count = stream.read(buffer)
            if (count == -1) break

            if (output.size() + count > MAX_IMAGE_BYTES) {
                throw ChatRequestException("사진은 10MiB 이하여야 해요.")
            }

            output.write(buffer, 0, count)
        }

        if (output.size() == 0) {
            throw ChatRequestException("선택한 사진이 비어 있어요.")
        }

        output.toByteArray()
    }
}
