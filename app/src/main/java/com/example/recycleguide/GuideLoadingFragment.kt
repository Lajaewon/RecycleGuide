
package com.example.recycleguide

import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup

import androidx.fragment.app.Fragment

import com.example.recycleguide.network.RetrofitClient
import com.example.recycleguide.network.WasteGuideRequest
import com.example.recycleguide.network.WasteGuideResponse

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.gson.Gson

import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response


class GuideLoadingFragment : Fragment() {

    // ==========================================
    // 요청 관리
    // ==========================================

    private var requestCall: Call<WasteGuideResponse>? = null

    // 중복 요청 방지
    private var requestInProgress = false

    // 화면 이동 중복 방지
    private var isNavigating = false


    // ==========================================
    // Fragment 화면 생성
    // ==========================================

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {

        return inflater.inflate(
            R.layout.fragment_guide_loading,
            container,
            false
        )
    }


    // ==========================================
    // 화면 생성 후 실행
    // ==========================================

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?
    ) {

        super.onViewCreated(view, savedInstanceState)

        Log.d(TAG, "GuideLoadingFragment 진입")

        // 화면 진입과 동시에 Gemini 가이드 요청
        startGuideRequest()
    }


    // ==========================================
    // Gemini 가이드 요청
    // ==========================================

    private fun startGuideRequest() {

        // 중복 요청 방지
        if (requestInProgress || isNavigating) {
            return
        }

        // 전달받은 JSON 확인
        val requestJson =
            arguments?.getString(ARG_REQUEST_JSON)

        if (requestJson.isNullOrBlank()) {

            showErrorDialog(
                "서버에 전달할 요청 데이터가 없습니다."
            )

            return
        }


        // JSON을 WasteGuideRequest 객체로 변환
        val request = try {

            Gson().fromJson(
                requestJson,
                WasteGuideRequest::class.java
            )

        } catch (e: Exception) {

            Log.e(TAG, "요청 데이터 변환 실패", e)

            null
        }


        if (request == null) {

            showErrorDialog(
                "요청 데이터를 확인할 수 없습니다."
            )

            return
        }


        // 요청 시작
        requestInProgress = true

        Log.d(TAG, "Gemini 가이드 요청 시작")
        Log.d(TAG, "서버 파일명: ${request.filename}")
        Log.d(TAG, "전송 객체 수: ${request.objects.size}")


        // ==========================================
        // FastAPI 서버 호출
        // ==========================================

        val call =
            RetrofitClient.api.generateGuide(request)

        requestCall = call

        call.enqueue(object : Callback<WasteGuideResponse> {

            // ======================================
            // 응답 수신
            // ======================================

            override fun onResponse(
                call: Call<WasteGuideResponse>,
                response: Response<WasteGuideResponse>
            ) {

                if (!isAdded || view == null) {
                    return
                }

                requestInProgress = false
                requestCall = null


                // HTTP 요청 성공
                if (response.isSuccessful) {

                    val result = response.body()

                    // Gemini 응답 데이터 검증
                    if (
                        result != null &&
                        result.success &&
                        !result.objects.isNullOrEmpty()
                    ) {

                        // 전체 응답을 JSON으로 변환
                        val responseJson =
                            Gson().toJson(result)

                        Log.d(
                            TAG,
                            "Gemini 안내 생성 성공"
                        )

                        Log.d(
                            TAG,
                            "객체별 안내문 개수: ${result.objects.size}"
                        )


                        // 객체별 답변 로그
                        result.objects.forEach { guide ->

                            Log.d(
                                TAG,
                                "객체 ${guide.predictionIndex + 1}: ${guide.wasteType}"
                            )

                            Log.d(
                                TAG,
                                "Gemini 답변: ${guide.answer}"
                            )
                        }


                        // 최종 결과 화면으로 이동
                        navigateToRegionInfo(responseJson)

                    } else {

                        // 응답 데이터가 비어 있는 경우
                        Log.e(
                            TAG,
                            "Gemini 응답 데이터가 비어 있습니다."
                        )

                        showErrorDialog(
                            result?.message
                                ?: "분리배출 가이드 생성에 실패했습니다."
                        )
                    }

                } else {

                    // HTTP 오류
                    val errorBody =
                        response.errorBody()?.string()

                    Log.e(
                        TAG,
                        "HTTP 오류: ${response.code()}, $errorBody"
                    )

                    showErrorDialog(
                        "서버 요청 실패 (${response.code()})"
                    )
                }
            }


            // ======================================
            // 통신 실패
            // ======================================

            override fun onFailure(
                call: Call<WasteGuideResponse>,
                t: Throwable
            ) {

                if (
                    call.isCanceled ||
                    !isAdded ||
                    view == null
                ) {
                    return
                }

                requestInProgress = false
                requestCall = null

                Log.e(
                    TAG,
                    "Gemini 서버 통신 실패",
                    t
                )

                showErrorDialog(
                    "네트워크 오류로 분리배출 안내를 불러오지 못했습니다."
                )
            }

        })
    }


    // ==========================================
    // 최종 결과 화면 이동
    // ==========================================

    private fun navigateToRegionInfo(
        responseJson: String
    ) {

        if (!isAdded || isNavigating) {
            return
        }

        isNavigating = true

        Log.d(
            TAG,
            "RegionInfoFragment 이동"
        )

        parentFragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            .replace(
                R.id.fragment_container,
                RegionInfoFragment.newInstance(responseJson)
            )
            .commit()
    }


    // ==========================================
    // 오류 및 재시도 처리
    // ==========================================

    private fun showErrorDialog(
        message: String
    ) {

        if (!isAdded) {
            return
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("가이드 생성 실패")
            .setMessage(
                "$message\n\n네트워크 상태를 확인한 후 다시 시도해 주세요."
            )
            .setCancelable(false)

            .setPositiveButton("다시 시도") { _, _ ->

                startGuideRequest()
            }

            .setNegativeButton("이전 화면") { _, _ ->

                parentFragmentManager.popBackStack()
            }

            .show()
    }


    // ==========================================
    // Fragment 종료 시 요청 정리
    // ==========================================

    override fun onDestroyView() {

        // 화면이 종료되면 진행 중인 요청 취소
        requestCall?.cancel()

        requestCall = null
        requestInProgress = false

        super.onDestroyView()
    }


    // ==========================================
    // Fragment 생성 함수
    // ==========================================

    companion object {

        private const val TAG =
            "GuideLoadingFragment"

        private const val ARG_REQUEST_JSON =
            "arg_request_json"


        fun newInstance(
            requestJson: String
        ): GuideLoadingFragment {

            return GuideLoadingFragment().apply {

                arguments = Bundle().apply {

                    putString(
                        ARG_REQUEST_JSON,
                        requestJson
                    )
                }
            }
        }
    }
}
