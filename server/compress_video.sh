#!/bin/bash

# Variables
VIDEO_DIR="inputvideo"
VIDEO_TITLE="input"
brightness_levels=(0 -0.2 -0.4 -0.6 -0.8)
contrast=1
resolutions=(["160","90"] ["320","180"] ["640","360"] ["960","540"] ["1280","720"])
bitrates=("250k" "500k" "750k" "1000k" "1500k")
output_files=()  # Array to store output file names

# Function to compress video
compressVideo() {
  # Navigate to the folder with the input video
  cd "$VIDEO_DIR" || exit

  # Create audio
  audio_file="${VIDEO_TITLE}_audio_128k.mp4"
  ffmpeg -i "$VIDEO_TITLE".avi -c:a aac -b:a 128k -vn "$audio_file"
  output_files+=("$audio_file")

  # Create bitrate compressions
  for level in "${brightness_levels[@]}"; do
    for i in "${!resolutions[@]}"; do
      resolution=("${resolutions[i]}")
      width="${resolution[0]}"
      height="${resolution[1]}"
      bitrate="${bitrates[i]}"
      video_file="${VIDEO_TITLE}_video_${level}b_${contrast}c_${width}x${height}_${bitrate}.mp4"
      ffmpeg -i "$VIDEO_TITLE".avi -vf "eq=brightness=$level:contrast=$contrast,scale=${width}:${height}" -c:v libx264 -b:v "$bitrate" -g 90 -an "$video_file"
      output_files+=("$video_file")
    done
  done
}

# Call the function
compressVideo

# Use MP4Box to create the DASH manifest
mp4box_command="MP4Box -dash 5000 -rap -profile dashavc264:onDemand -mpd-title ${VIDEO_TITLE} -out manifest.mpd -frag 2000"
for file in "${output_files[@]}"; do
  mp4box_command+=" $file"
done

# Execute the MP4Box command
eval $mp4box_command

