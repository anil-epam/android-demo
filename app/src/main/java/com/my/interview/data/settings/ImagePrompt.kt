package com.my.interview.data.settings

/**
 * The image-read prompt the app starts with (copied from the original notes, typos included).
 * The user can change it in Configurations > Image reading; this is what "Reset to default" restores.
 */
const val DEFAULT_IMAGE_PROMPT =
    "Extract all readable text from the image accurately, including the complete scenario, question, and all answer options. " +
        "Preserve the original wording and ensure answer options remain in their exact original order. " +
        "Return valid JSON only in this format: { \"question\": { \"scenario\": \"...\", \"question\": \"...\", " +
        "\"options\": [ \"A. ...\", \"B. ...\", \"C. ...\", \"D. ...\",\"E. ...\"if available) ] }, \"answer\": \"\" } . " +
        "Include only options present in the image.Do not paraphrase, modify, or rearrange any extracted text. " +
        "Fill the answer field with correct otption to choose. Return clean, valid JSON without Markdown or explanations."
