#include <jni.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <cerrno>
#include <cstdio>
#include <filesystem>
#include <new>
#include <string>
#include <vector>

extern "C" {
#include <libavcodec/codec_par.h>
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/avutil.h>
#include <libavutil/channel_layout.h>
#include <libavutil/dict.h>
#include <libavutil/error.h>
#include <libavutil/mem.h>
}

namespace {
constexpr int kCompleted = 0;
constexpr int kStopped = 1;
constexpr int kInputBufferSize = 64 * 1024;
constexpr int kPreheaderPacketLimit = 512;
constexpr int64_t kPreheaderByteLimit = 4LL * 1024LL * 1024LL;

enum class NativeStep : int {
    None = 0,
    InputContextAlloc = 101,
    CustomAvioAlloc = 102,
    InputFormatLookup = 103,
    OpenInput = 104,
    FindStreamInfo = 105,
    InputStreamDiscovery = 106,
    VideoParametersInvalid = 107,
    AudioParametersInvalid = 108,
    OutputContextAlloc = 201,
    OutputStreamCreate = 202,
    CodecParametersCopy = 203,
    NoMappableStream = 204,
    OutputIoOpen = 205,
    WriteHeader = 206,
    PacketAlloc = 207,
    ReadPacket = 208,
    WritePacket = 209,
    NoTimestamp = 210,
    WriteTrailer = 211,
};

enum class InputKind {
    File,
    JavaStream,
};

struct RemuxSession {
    InputKind input_kind{InputKind::File};
    std::string input_path;
    std::string output_directory;
    int segment_duration_seconds{2};
    int playlist_segment_count{5};
    std::atomic_bool stop_requested{false};
    std::atomic_int copied_stream_count{0};
    std::atomic_int native_step{static_cast<int>(NativeStep::None)};
    std::atomic_int av_error_code{0};
    std::atomic_int input_stream_count{0};
    std::atomic_int video_stream_count{0};
    std::atomic_int audio_stream_count{0};
    std::atomic_int mapped_stream_count{0};
    std::atomic_bool input_format_detected{false};
    std::atomic_bool first_packet_seen{false};
    std::atomic_bool first_keyframe_seen{false};
    std::atomic_llong packets_read{0};
    std::atomic_llong packets_written{0};
    std::atomic_int video_codec_id{0};
    std::atomic_int video_width{0};
    std::atomic_int video_height{0};
    std::atomic_int audio_codec_id{0};
    std::atomic_int audio_sample_rate{0};
    std::atomic_llong timestamp_adjustment_count{0};
    jobject input_stream{nullptr};
    jbyteArray input_buffer{nullptr};
    jmethodID input_read_method{nullptr};
    JNIEnv* run_environment{nullptr};
};

int failure_result(RemuxSession* session, NativeStep step, int av_error_code) {
    if (session != nullptr) {
        session->native_step.store(static_cast<int>(step));
        session->av_error_code.store(av_error_code);
    }
    return -static_cast<int>(step);
}

std::string jstring_to_utf8(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

void discard_ffmpeg_log(void*, int, const char*, va_list) {}

int interrupt_callback(void* opaque) {
    auto* session = static_cast<RemuxSession*>(opaque);
    return session != nullptr && session->stop_requested.load() ? 1 : 0;
}

int read_java_stream(void* opaque, uint8_t* buffer, int buffer_size) {
    auto* session = static_cast<RemuxSession*>(opaque);
    if (session == nullptr || session->stop_requested.load()) return AVERROR_EXIT;
    JNIEnv* env = session->run_environment;
    if (env == nullptr || session->input_stream == nullptr || session->input_buffer == nullptr) {
        return AVERROR(EIO);
    }
    const int requested = std::min(buffer_size, kInputBufferSize);
    const jint read_count = env->CallIntMethod(
        session->input_stream,
        session->input_read_method,
        session->input_buffer,
        0,
        requested
    );
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return session->stop_requested.load() ? AVERROR_EXIT : AVERROR(EIO);
    }
    if (read_count < 0) return AVERROR_EOF;
    if (read_count == 0) return AVERROR(EAGAIN);
    env->GetByteArrayRegion(session->input_buffer, 0, read_count, reinterpret_cast<jbyte*>(buffer));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return AVERROR(EIO);
    }
    return read_count;
}

bool fill_missing_adts_parameters(AVCodecParameters* parameters, const AVPacket* packet) {
    if (parameters == nullptr || packet == nullptr || parameters->codec_id != AV_CODEC_ID_AAC ||
        parameters->sample_rate > 0 || packet->data == nullptr || packet->size < 7
    ) {
        return false;
    }
    static constexpr std::array<int, 13> sample_rates = {
        96000, 88200, 64000, 48000, 44100, 32000, 24000,
        22050, 16000, 12000, 11025, 8000, 7350,
    };
    const int scan_limit = std::min(packet->size - 7, 256);
    for (int offset = 0; offset <= scan_limit; ++offset) {
        const uint8_t* header = packet->data + offset;
        if (header[0] != 0xFF || (header[1] & 0xF6) != 0xF0) continue;
        const int sample_rate_index = (header[2] >> 2) & 0x0F;
        if (sample_rate_index >= static_cast<int>(sample_rates.size())) continue;
        parameters->sample_rate = sample_rates[sample_rate_index];
        const int channel_configuration = ((header[2] & 0x01) << 2) | ((header[3] >> 6) & 0x03);
        if (parameters->ch_layout.nb_channels == 0 && channel_configuration > 0) {
            av_channel_layout_default(&parameters->ch_layout, channel_configuration);
        }
        return true;
    }
    return false;
}

bool needs_adts_preflight(const AVFormatContext* input) {
    if (input == nullptr) return false;
    for (unsigned int index = 0; index < input->nb_streams; ++index) {
        const AVCodecParameters* parameters = input->streams[index]->codecpar;
        if (parameters->codec_type == AVMEDIA_TYPE_AUDIO &&
            parameters->codec_id == AV_CODEC_ID_AAC && parameters->sample_rate <= 0
        ) {
            return true;
        }
    }
    return false;
}

void record_input_packet(RemuxSession* session, AVFormatContext* input, const AVPacket* packet) {
    if (session == nullptr || input == nullptr || packet == nullptr) return;
    session->first_packet_seen.store(true);
    session->packets_read.fetch_add(1);
    if (packet->stream_index >= 0 &&
        static_cast<unsigned int>(packet->stream_index) < input->nb_streams &&
        input->streams[packet->stream_index]->codecpar->codec_type == AVMEDIA_TYPE_VIDEO &&
        (packet->flags & AV_PKT_FLAG_KEY) != 0
    ) {
        session->first_keyframe_seen.store(true);
    }
}

int write_mapped_packet(
    RemuxSession* session,
    AVFormatContext* input,
    AVFormatContext* output,
    const std::vector<int>& stream_map,
    std::vector<int64_t>* last_dts,
    AVPacket* packet,
    bool* saw_timestamp
) {
    if (packet->stream_index < 0 ||
        static_cast<unsigned int>(packet->stream_index) >= stream_map.size() ||
        stream_map[packet->stream_index] < 0
    ) {
        return 0;
    }
    AVStream* input_stream = input->streams[packet->stream_index];
    AVStream* output_stream = output->streams[stream_map[packet->stream_index]];
    *saw_timestamp = *saw_timestamp || packet->pts != AV_NOPTS_VALUE || packet->dts != AV_NOPTS_VALUE;
    av_packet_rescale_ts(packet, input_stream->time_base, output_stream->time_base);
    if (packet->duration <= 0 && input_stream->codecpar->codec_type == AVMEDIA_TYPE_AUDIO &&
        input_stream->codecpar->sample_rate > 0
    ) {
        int frame_samples = av_get_audio_frame_duration2(input_stream->codecpar, packet->size);
        if (frame_samples <= 0) {
            switch (input_stream->codecpar->codec_id) {
                case AV_CODEC_ID_AAC: frame_samples = 1024; break;
                case AV_CODEC_ID_AC3:
                case AV_CODEC_ID_EAC3: frame_samples = 1536; break;
                case AV_CODEC_ID_MP2:
                case AV_CODEC_ID_MP3: frame_samples = 1152; break;
                default: break;
            }
        }
        if (frame_samples > 0) {
            packet->duration = av_rescale_q(
                frame_samples,
                AVRational{1, input_stream->codecpar->sample_rate},
                output_stream->time_base
            );
        }
    }
    const int output_index = output_stream->index;
    int64_t& previous_dts = (*last_dts)[output_index];
    bool adjusted_timestamp = false;
    if (packet->dts == AV_NOPTS_VALUE) {
        packet->dts = packet->pts != AV_NOPTS_VALUE
            ? packet->pts
            : (previous_dts == AV_NOPTS_VALUE ? 0 : previous_dts + std::max<int64_t>(packet->duration, 1));
        adjusted_timestamp = true;
    }
    if (previous_dts != AV_NOPTS_VALUE && packet->dts <= previous_dts) {
        const int64_t composition_offset = packet->pts != AV_NOPTS_VALUE
            ? std::max<int64_t>(packet->pts - packet->dts, 0)
            : 0;
        packet->dts = previous_dts + std::max<int64_t>(packet->duration, 1);
        packet->pts = packet->dts + composition_offset;
        adjusted_timestamp = true;
    } else if (packet->pts == AV_NOPTS_VALUE || packet->pts < packet->dts) {
        packet->pts = packet->dts;
        adjusted_timestamp = true;
    }
    previous_dts = packet->dts;
    if (adjusted_timestamp) session->timestamp_adjustment_count.fetch_add(1);
    packet->stream_index = output_stream->index;
    packet->pos = -1;
    const int write_result = av_interleaved_write_frame(output, packet);
    if (write_result >= 0) session->packets_written.fetch_add(1);
    return write_result;
}

int remux(RemuxSession* session) {
    if (session == nullptr) return -static_cast<int>(NativeStep::InputContextAlloc);
    av_log_set_callback(discard_ffmpeg_log);

    std::error_code storage_error;
    std::filesystem::create_directories(session->output_directory, storage_error);
    if (storage_error) {
        return failure_result(session, NativeStep::OutputIoOpen, -storage_error.value());
    }

    AVFormatContext* input = nullptr;
    AVFormatContext* output = nullptr;
    AVIOContext* custom_input = nullptr;
    AVPacket* packet = nullptr;
    AVDictionary* mux_options = nullptr;
    std::vector<AVPacket*> preheader_packets;
    int result = failure_result(session, NativeStep::OpenInput, 0);

    if (session->input_kind == InputKind::JavaStream) {
        input = avformat_alloc_context();
        auto* input_buffer = static_cast<unsigned char*>(av_malloc(kInputBufferSize));
        if (input == nullptr || input_buffer == nullptr) {
            av_free(input_buffer);
            result = failure_result(session, NativeStep::InputContextAlloc, AVERROR(ENOMEM));
            goto cleanup;
        }
        custom_input = avio_alloc_context(
            input_buffer,
            kInputBufferSize,
            0,
            session,
            read_java_stream,
            nullptr,
            nullptr
        );
        if (custom_input == nullptr) {
            av_free(input_buffer);
            result = failure_result(session, NativeStep::CustomAvioAlloc, AVERROR(ENOMEM));
            goto cleanup;
        }
        input->pb = custom_input;
        input->flags |= AVFMT_FLAG_CUSTOM_IO;
        const AVInputFormat* mpeg_ts = av_find_input_format("mpegts");
        if (mpeg_ts == nullptr) {
            result = failure_result(session, NativeStep::InputFormatLookup, AVERROR_DEMUXER_NOT_FOUND);
            goto cleanup;
        }
        const int open_result = avformat_open_input(&input, nullptr, mpeg_ts, nullptr);
        if (open_result < 0) {
            result = failure_result(session, NativeStep::OpenInput, open_result);
            goto cleanup;
        }
    } else {
        const int open_result = avformat_open_input(&input, session->input_path.c_str(), nullptr, nullptr);
        if (open_result < 0) {
            result = failure_result(session, NativeStep::OpenInput, open_result);
            goto cleanup;
        }
    }
    session->input_format_detected.store(input->iformat != nullptr);
    input->interrupt_callback.callback = interrupt_callback;
    input->interrupt_callback.opaque = session;
    {
        const int stream_info_result = avformat_find_stream_info(input, nullptr);
        if (stream_info_result < 0) {
            result = failure_result(session, NativeStep::FindStreamInfo, stream_info_result);
            goto cleanup;
        }
    }
    session->input_stream_count.store(static_cast<int>(input->nb_streams));
    if (input->nb_streams == 0) {
        result = failure_result(session, NativeStep::InputStreamDiscovery, AVERROR_STREAM_NOT_FOUND);
        goto cleanup;
    }

    for (unsigned int index = 0; index < input->nb_streams; ++index) {
        AVCodecParameters* parameters = input->streams[index]->codecpar;
        if (parameters->codec_type == AVMEDIA_TYPE_VIDEO) {
            session->video_stream_count.fetch_add(1);
            if (session->video_codec_id.load() == 0) {
                session->video_codec_id.store(parameters->codec_id);
                session->video_width.store(parameters->width);
                session->video_height.store(parameters->height);
            }
        } else if (parameters->codec_type == AVMEDIA_TYPE_AUDIO) {
            session->audio_stream_count.fetch_add(1);
            if (session->audio_codec_id.load() == 0) {
                session->audio_codec_id.store(parameters->codec_id);
                session->audio_sample_rate.store(parameters->sample_rate);
            }
        }
    }

    packet = av_packet_alloc();
    if (packet == nullptr) {
        result = failure_result(session, NativeStep::PacketAlloc, AVERROR(ENOMEM));
        goto cleanup;
    }
    {
        int buffered_packet_count = 0;
        int64_t buffered_bytes = 0;
        while (needs_adts_preflight(input) &&
            buffered_packet_count < kPreheaderPacketLimit && buffered_bytes < kPreheaderByteLimit &&
            !session->stop_requested.load()
        ) {
            const int read_result = av_read_frame(input, packet);
            if (read_result == AVERROR_EOF) break;
            if (read_result < 0) {
                if (session->stop_requested.load()) break;
                result = failure_result(session, NativeStep::ReadPacket, read_result);
                goto cleanup;
            }
            record_input_packet(session, input, packet);
            buffered_packet_count++;
            buffered_bytes += packet->size;
            if (packet->stream_index >= 0 &&
                static_cast<unsigned int>(packet->stream_index) < input->nb_streams
            ) {
                fill_missing_adts_parameters(input->streams[packet->stream_index]->codecpar, packet);
            }
            AVPacket* buffered = av_packet_clone(packet);
            av_packet_unref(packet);
            if (buffered == nullptr) {
                result = failure_result(session, NativeStep::PacketAlloc, AVERROR(ENOMEM));
                goto cleanup;
            }
            preheader_packets.push_back(buffered);
        }
    }

    {
        const std::string playlist_path = session->output_directory + "/index.m3u8";
        const int output_context_result =
            avformat_alloc_output_context2(&output, nullptr, "hls", playlist_path.c_str());
        if (output_context_result < 0 || output == nullptr) {
            result = failure_result(
                session,
                NativeStep::OutputContextAlloc,
                output_context_result < 0 ? output_context_result : AVERROR(ENOMEM)
            );
            goto cleanup;
        }

        std::vector<int> stream_map(input->nb_streams, -1);
        for (unsigned int index = 0; index < input->nb_streams; ++index) {
            AVStream* input_stream = input->streams[index];
            const AVMediaType type = input_stream->codecpar->codec_type;
            if (type != AVMEDIA_TYPE_AUDIO && type != AVMEDIA_TYPE_VIDEO) continue;
            if (type == AVMEDIA_TYPE_VIDEO) {
                if (input_stream->codecpar->width <= 0 || input_stream->codecpar->height <= 0) {
                    continue;
                }
            } else {
                if (input_stream->codecpar->sample_rate <= 0) {
                    continue;
                }
            }
            if (avformat_query_codec(
                    output->oformat,
                    input_stream->codecpar->codec_id,
                    FF_COMPLIANCE_NORMAL
                ) == 0
            ) {
                continue;
            }
            AVStream* output_stream = avformat_new_stream(output, nullptr);
            if (output_stream == nullptr) {
                result = failure_result(session, NativeStep::OutputStreamCreate, AVERROR(ENOMEM));
                goto cleanup;
            }
            const int copy_result = avcodec_parameters_copy(output_stream->codecpar, input_stream->codecpar);
            if (copy_result < 0) {
                result = failure_result(session, NativeStep::CodecParametersCopy, copy_result);
                goto cleanup;
            }
            output_stream->codecpar->codec_tag = 0;
            output_stream->time_base = input_stream->time_base;
            stream_map[index] = output_stream->index;
            session->copied_stream_count.fetch_add(1);
            session->mapped_stream_count.fetch_add(1);
        }
        for (unsigned int index = 0; index < input->nb_streams; ++index) {
            AVCodecParameters* parameters = input->streams[index]->codecpar;
            if (parameters->codec_type == AVMEDIA_TYPE_VIDEO && session->video_codec_id.load() != 0) {
                session->video_width.store(parameters->width);
                session->video_height.store(parameters->height);
            } else if (parameters->codec_type == AVMEDIA_TYPE_AUDIO &&
                session->audio_codec_id.load() == parameters->codec_id
            ) {
                session->audio_sample_rate.store(parameters->sample_rate);
            }
        }
        if (session->copied_stream_count.load() == 0) {
            result = failure_result(session, NativeStep::NoMappableStream, AVERROR_STREAM_NOT_FOUND);
            goto cleanup;
        }

        const std::string segment_pattern = session->output_directory + "/segment_%05d.ts";
        const std::string segment_duration = std::to_string(session->segment_duration_seconds);
        const std::string list_size = std::to_string(session->playlist_segment_count);
        av_dict_set(&mux_options, "hls_time", segment_duration.c_str(), 0);
        av_dict_set(&mux_options, "hls_list_size", list_size.c_str(), 0);
        av_dict_set(&mux_options, "hls_flags", "independent_segments+temp_file", 0);
        av_dict_set(&mux_options, "hls_segment_filename", segment_pattern.c_str(), 0);

        if ((output->oformat->flags & AVFMT_NOFILE) == 0) {
            const int output_open_result = avio_open(&output->pb, playlist_path.c_str(), AVIO_FLAG_WRITE);
            if (output_open_result < 0) {
                result = failure_result(session, NativeStep::OutputIoOpen, output_open_result);
                goto cleanup;
            }
        }
        const int header_result = avformat_write_header(output, &mux_options);
        if (header_result < 0) {
            result = failure_result(session, NativeStep::WriteHeader, header_result);
            goto cleanup;
        }

        bool saw_timestamp = false;
        std::vector<int64_t> last_dts(output->nb_streams, AV_NOPTS_VALUE);
        for (AVPacket*& buffered_packet : preheader_packets) {
            const int write_result = write_mapped_packet(
                session,
                input,
                output,
                stream_map,
                &last_dts,
                buffered_packet,
                &saw_timestamp
            );
            av_packet_free(&buffered_packet);
            if (write_result < 0) {
                result = failure_result(session, NativeStep::WritePacket, write_result);
                goto cleanup;
            }
        }
        preheader_packets.clear();
        while (!session->stop_requested.load()) {
            const int read_result = av_read_frame(input, packet);
            if (read_result == AVERROR_EOF) break;
            if (read_result < 0) {
                if (session->stop_requested.load()) break;
                result = failure_result(session, NativeStep::ReadPacket, read_result);
                goto cleanup;
            }
            record_input_packet(session, input, packet);
            const int write_result = write_mapped_packet(
                session,
                input,
                output,
                stream_map,
                &last_dts,
                packet,
                &saw_timestamp
            );
            if (write_result < 0) {
                av_packet_unref(packet);
                result = failure_result(session, NativeStep::WritePacket, write_result);
                goto cleanup;
            }
            av_packet_unref(packet);
        }
        if (!saw_timestamp) {
            result = failure_result(session, NativeStep::NoTimestamp, AVERROR_INVALIDDATA);
            goto cleanup;
        }
        const int trailer_result = av_write_trailer(output);
        if (trailer_result < 0) {
            result = failure_result(session, NativeStep::WriteTrailer, trailer_result);
            goto cleanup;
        }
        result = session->stop_requested.load() ? kStopped : kCompleted;
    }

cleanup:
    av_dict_free(&mux_options);
    for (AVPacket*& buffered_packet : preheader_packets) av_packet_free(&buffered_packet);
    av_packet_free(&packet);
    if (output != nullptr) {
        if (output->pb != nullptr) avio_closep(&output->pb);
        avformat_free_context(output);
    }
    if (input != nullptr && custom_input != nullptr) input->pb = nullptr;
    avformat_close_input(&input);
    avio_context_free(&custom_input);
    return result;
}

RemuxSession* create_session(
    const std::string& output_directory,
    int segment_duration_seconds,
    int playlist_segment_count
) {
    auto* session = new (std::nothrow) RemuxSession();
    if (session == nullptr) return nullptr;
    session->output_directory = output_directory;
    session->segment_duration_seconds = segment_duration_seconds;
    session->playlist_segment_count = playlist_segment_count;
    return session;
}
}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_recthor_torchplayer_playback_timeshift_NativeTimeshiftBridge_createFile(
    JNIEnv* env,
    jobject,
    jstring input_path,
    jstring output_directory,
    jint segment_duration_seconds,
    jint playlist_segment_count
) {
    auto* session = create_session(
        jstring_to_utf8(env, output_directory),
        segment_duration_seconds,
        playlist_segment_count
    );
    if (session != nullptr) session->input_path = jstring_to_utf8(env, input_path);
    return reinterpret_cast<jlong>(session);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_recthor_torchplayer_playback_timeshift_NativeTimeshiftBridge_createStream(
    JNIEnv* env,
    jobject,
    jobject input_stream,
    jstring output_directory,
    jint segment_duration_seconds,
    jint playlist_segment_count
) {
    if (input_stream == nullptr) return 0;
    auto* session = create_session(
        jstring_to_utf8(env, output_directory),
        segment_duration_seconds,
        playlist_segment_count
    );
    if (session == nullptr) return 0;
    session->input_kind = InputKind::JavaStream;
    const jclass input_class = env->GetObjectClass(input_stream);
    session->input_read_method = env->GetMethodID(input_class, "read", "([BII)I");
    env->DeleteLocalRef(input_class);
    const jbyteArray local_buffer = env->NewByteArray(kInputBufferSize);
    session->input_stream = env->NewGlobalRef(input_stream);
    session->input_buffer = static_cast<jbyteArray>(env->NewGlobalRef(local_buffer));
    if (local_buffer != nullptr) env->DeleteLocalRef(local_buffer);
    if (env->ExceptionCheck() || session->input_read_method == nullptr ||
        session->input_stream == nullptr || session->input_buffer == nullptr
    ) {
        env->ExceptionClear();
        if (session->input_stream != nullptr) env->DeleteGlobalRef(session->input_stream);
        if (session->input_buffer != nullptr) env->DeleteGlobalRef(session->input_buffer);
        delete session;
        return 0;
    }
    return reinterpret_cast<jlong>(session);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_recthor_torchplayer_playback_timeshift_NativeTimeshiftBridge_run(JNIEnv* env, jobject, jlong handle) {
    auto* session = reinterpret_cast<RemuxSession*>(handle);
    if (session == nullptr) return -static_cast<int>(NativeStep::InputContextAlloc);
    session->run_environment = env;
    const int result = remux(session);
    session->run_environment = nullptr;
    return result;
}

extern "C" JNIEXPORT jlongArray JNICALL
Java_com_recthor_torchplayer_playback_timeshift_NativeTimeshiftBridge_diagnostic(
    JNIEnv* env,
    jobject,
    jlong handle
) {
    auto* session = reinterpret_cast<RemuxSession*>(handle);
    constexpr jsize field_count = 17;
    jlongArray result = env->NewLongArray(field_count);
    if (result == nullptr) return nullptr;
    std::array<jlong, field_count> values{};
    if (session != nullptr) {
        values = {
            session->native_step.load(),
            session->av_error_code.load(),
            session->input_stream_count.load(),
            session->video_stream_count.load(),
            session->audio_stream_count.load(),
            session->mapped_stream_count.load(),
            session->input_format_detected.load() ? 1 : 0,
            session->first_packet_seen.load() ? 1 : 0,
            session->first_keyframe_seen.load() ? 1 : 0,
            session->packets_read.load(),
            session->packets_written.load(),
            session->video_codec_id.load(),
            session->video_width.load(),
            session->video_height.load(),
            session->audio_codec_id.load(),
            session->audio_sample_rate.load(),
            session->timestamp_adjustment_count.load(),
        };
    }
    env->SetLongArrayRegion(result, 0, field_count, values.data());
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_recthor_torchplayer_playback_timeshift_NativeTimeshiftBridge_requestStop(JNIEnv*, jobject, jlong handle) {
    auto* session = reinterpret_cast<RemuxSession*>(handle);
    if (session != nullptr) session->stop_requested.store(true);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_recthor_torchplayer_playback_timeshift_NativeTimeshiftBridge_copiedStreamCount(
    JNIEnv*, jobject, jlong handle
) {
    auto* session = reinterpret_cast<RemuxSession*>(handle);
    return session == nullptr ? 0 : session->copied_stream_count.load();
}

extern "C" JNIEXPORT void JNICALL
Java_com_recthor_torchplayer_playback_timeshift_NativeTimeshiftBridge_release(JNIEnv* env, jobject, jlong handle) {
    auto* session = reinterpret_cast<RemuxSession*>(handle);
    if (session == nullptr) return;
    if (session->input_stream != nullptr) env->DeleteGlobalRef(session->input_stream);
    if (session->input_buffer != nullptr) env->DeleteGlobalRef(session->input_buffer);
    delete session;
}
