#!/bin/bash

# Recording
log_file="video_processing.log"
exec > >(tee -i $log_file)
exec 2>&1

# Log: Print usage information
usage() {
    echo "Usage: $0 -i input_video -o output_dir"
    exit 1
}

# Parse command line arguments
while getopts "i:o:" opt; do
    case $opt in
        i) input_video="$OPTARG" ;;
        o) output_dir="$OPTARG" ;;
        *) usage ;;
    esac
done

# Check if necessary parameters are provided
if [ -z "$input_video" ] || [ -z "$output_dir" ]; then
    usage
fi

# Check if input video file exists
if [ ! -f "$input_video" ]; then
    echo "Error: Input video file '$input_video' does not exist."
    exit 1
fi

# Get input video filename without extension
input_video_name=$(basename -s .mp4 "$input_video")

# Create a new output directory based on the input video name
new_output_dir="${output_dir}/${input_video_name}_output"
mkdir -p "$new_output_dir"

# Define bitrates and brightness levels
bitrates=("250k" "500k" "750k" "1000k" "1500k")
brightness_levels=("+0.2" "-0.2" "0.0" "-0.4" "-0.6")

# Ensure only one playlist and manifest are generated
playlist_file="${new_output_dir}/playlist.m3u8"
manifest_file="${new_output_dir}/manifest.mpd"
echo "#EXTM3U" > "$playlist_file"

mp4box_command="MP4Box -dash 4000 -frag 4000 -profile onDemand -out ${manifest_file}"

# Use ffmpeg for video encoding and brightness adjustment
for bitrate in "${bitrates[@]}"; do
    resolution="640x360"
    if [ "$bitrate" == "750k" ] || [ "$bitrate" == "1000k" ]; then
        resolution="1280x720"
    elif [ "$bitrate" == "1500k" ]; then
        resolution="1920x1080"
    fi
    
    output_file="${new_output_dir}/${input_video_name}_output_${bitrate}.mp4"
    echo "Encoding at bitrate: $bitrate"
    ffmpeg -i "$input_video" -c:v libx264 -preset fast -b:v "$bitrate" -bufsize $(echo "$bitrate" | tr -d 'k')000 -c:a aac -b:a 128k -strict experimental "$output_file"
    
    for brightness in "${brightness_levels[@]}"; do
        output_brightness_file="${new_output_dir}/${input_video_name}_output_${bitrate}_brightness_$(echo $brightness | tr -d '-').mp4"
        echo "Adjusting brightness by $brightness for $bitrate bitrate"
        ffmpeg -i "$output_file" -vf "eq=brightness=$brightness" -c:v libx264 -preset fast -c:a aac -b:a 128k -strict experimental "$output_brightness_file"
        
        segment_prefix="${new_output_dir}/${input_video_name}_output_${bitrate}_brightness_$(echo $brightness | tr -d '-').ts"
        hls_file="${new_output_dir}/${input_video_name}_output_${bitrate}_brightness_$(echo $brightness | tr -d '-').m3u8"
        ffmpeg -i "${output_brightness_file}" -codec: copy -start_number 0 -hls_time 10 -hls_list_size 0 -hls_segment_filename "${segment_prefix}" -f hls "${hls_file}"

        echo "#EXT-X-STREAM-INF:BANDWIDTH=$(echo "$bitrate" | tr -d 'k')000,RESOLUTION=$resolution" >> "$playlist_file"
        echo "${input_video_name}_output_${bitrate}_brightness_$(echo $brightness | tr -d '-').m3u8" >> "$playlist_file"

        mp4box_command+=" ${output_brightness_file}#video:id=${bitrate}_${brightness}"
    done
done

# Use MP4Box to generate a single DASH manifest file
echo "Packaging with MP4Box"
eval $mp4box_command

echo "Processing completed. Check $log_file for details."
