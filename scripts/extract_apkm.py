#!/usr/bin/env python3
"""Extract base APK from APKM (split APK bundle) files."""
import zipfile
import os
import sys
import shutil

def extract_base_apk(apkm_path, output_dir):
    """Extract base.apk from APKM file."""
    with zipfile.ZipFile(apkm_path, 'r') as z:
        # Find base.apk or base-master.apk
        base_names = [n for n in z.namelist() if n.startswith('base') and n.endswith('.apk')]
        if not base_names:
            # Try any .apk that's not a split
            base_names = [n for n in z.namelist() if n.endswith('.apk') and 'split' not in n.lower()]
        
        if not base_names:
            print(f"No base APK found in {apkm_path}")
            return None
        
        base_name = base_names[0]
        print(f"Extracting {base_name} from {os.path.basename(apkm_path)}")
        
        # Extract to temp location
        z.extract(base_name, output_dir)
        extracted_path = os.path.join(output_dir, base_name)
        
        # Rename to package-version.apk
        pkg_name = os.path.basename(apkm_path).split('_')[0]
        version_part = os.path.basename(apkm_path).split('_')[1].split('-')[0]
        new_name = f"{pkg_name}-{version_part}.apk"
        new_path = os.path.join(output_dir, new_name)
        
        shutil.move(extracted_path, new_path)
        print(f"Saved as {new_name}")
        return new_path

def main():
    downloads_dir = r"C:\Users\arsal\Downloads"
    binaries_dir = r"C:\Users\arsal\Desktop\code\NexFusion\NexFusion-Extras\bundles\extras\binaries"
    
    apkm_files = [f for f in os.listdir(downloads_dir) if f.endswith('.apkm')]
    
    for apkm in apkm_files:
        apkm_path = os.path.join(downloads_dir, apkm)
        try:
            extract_base_apk(apkm_path, binaries_dir)
        except Exception as e:
            print(f"Error extracting {apkm}: {e}")

if __name__ == "__main__":
    main()