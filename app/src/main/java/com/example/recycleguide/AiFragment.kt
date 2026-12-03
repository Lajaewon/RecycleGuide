package com.example.recycleguide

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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import kotlin.math.roundToInt

class AiFragment : Fragment(R.layout.fragment_ai) {

    // 홈 탭을 갔다 와도, 같은 Activity 안에서는 대화 내용을 유지합니다.
    private val chatState: AiChatViewModel by lazy {
        ViewModelProvider(requireActivity())[AiChatViewModel::class.java]
    }

    // 사진 선택기에서 고른 사진의 Uri를 받습니다.
    private val photoPicker = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        // 사진 선택을 취소하면 기존 첨부 사진을 그대로 둡니다.
        if (uri != null) {
            chatState.selectedPhoto = uri
            view?.let { updatePhotoPreview(it) }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val attachButton = view.findViewById<View>(R.id.btn_attach_photo)
        val sendButton = view.findViewById<View>(R.id.btn_send)
        val messageInput = view.findViewById<EditText>(R.id.edit_message)
        val chatMessages = view.findViewById<LinearLayout>(R.id.chat_messages)
        val chatScroll = view.findViewById<ScrollView>(R.id.chat_scroll)

        // 화면이 다시 열리면 기존 말풍선과 첨부 미리보기를 표시합니다.
        chatState.messages.forEach { addUserBubble(chatMessages, it) }
        updatePhotoPreview(view)

        if (chatState.messages.isNotEmpty()) {
            scrollToLatest(chatScroll, chatMessages)
        }

        attachButton.setOnClickListener {
            photoPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }

        val removePhotoButton = view.findViewById<View>(R.id.btn_remove_photo)

        removePhotoButton.setOnClickListener {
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

            val message = AiChatMessage(text = question, photoUri = photo)
            chatState.messages.add(message)
            addUserBubble(chatMessages, message)

            // 서버 연결 단계에서 message.text와 message.photoUri를 사용합니다.

            messageInput.text.clear()
            chatState.selectedPhoto = null
            updatePhotoPreview(view)
            scrollToLatest(chatScroll, chatMessages)
        }
    }

    private fun updatePhotoPreview(root: View) {
        val preview = root.findViewById<View>(R.id.attachment_preview)
        val image = root.findViewById<ImageView>(R.id.attachment_image)
        val photo = chatState.selectedPhoto

        image.setImageURI(photo)
        preview.visibility = if (photo == null) View.GONE else View.VISIBLE
    }

    private fun addUserBubble(container: LinearLayout, message: AiChatMessage) {
        val bubble = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                gravity = Gravity.END
                topMargin = dp(10)
                marginStart = dp(32)
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#D9F0E2"))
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
                maxWidth = dp(240)
                setTextColor(Color.parseColor("#18372B"))
            }
            bubble.addView(textView)
        }

        container.addView(bubble)
    }

    private fun scrollToLatest(scroll: ScrollView, messages: LinearLayout) {
        scroll.post {
            scroll.smoothScrollTo(0, messages.bottom)
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).roundToInt()
    }
}

data class AiChatMessage(
    val text: String,
    val photoUri: Uri?
)

class AiChatViewModel : ViewModel() {
    val messages = mutableListOf<AiChatMessage>()
    var selectedPhoto: Uri? = null
}
