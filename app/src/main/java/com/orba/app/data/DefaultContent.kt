package com.orba.app.data

import com.orba.app.model.CourseLesson
import com.orba.app.model.CourseUnit
import com.orba.app.model.Scenario

object DefaultContent {

    val featuredScenarios = listOf(
        Scenario(
            id = "tip_debate",
            title = "0% Tip Debate",
            subtitle = "After terrible service",
            emoji = "🧾",
            category = "Featured",
            gradientStartHex = 0xFF2C3E50,
            gradientEndHex = 0xFF4CA1AF,
            openingLine = "Wait, you're seriously leaving a zero percent tip? The waiter was slow, sure, but come on!",
            systemContext = "Roleplay: We just finished eating at a restaurant with slow, rude service. You are a friend debating whether leaving a 0% tip is fair."
        ),
        Scenario(
            id = "coffee_order",
            title = "At the Coffee Shop",
            subtitle = "Ordering your custom drink",
            emoji = "☕",
            category = "Featured",
            gradientStartHex = 0xFF614385,
            gradientEndHex = 0xFF516395,
            openingLine = "Hey! Welcome to Bean & Brew. What can I get started for you today?",
            systemContext = "Roleplay: You are a friendly barista at a busy specialty coffee shop. Ask about size, milk preference, and whether it's for here or to go."
        ),
        Scenario(
            id = "job_interview",
            title = "Tech Job Interview",
            subtitle = "Nail the tough questions",
            emoji = "💼",
            category = "Featured",
            gradientStartHex = 0xFF134E5E,
            gradientEndHex = 0xFF71B280,
            openingLine = "Thanks for coming in today. To kick things off, tell me about a tricky problem you solved recently.",
            systemContext = "Roleplay: You are an encouraging but sharp hiring manager conducting a technical/engineering job interview."
        )
    )

    val popularScenarios = listOf(
        Scenario(
            id = "music_taste",
            title = "Music Wrapped",
            subtitle = "Sharing your taste",
            emoji = "🎧",
            category = "Popular",
            gradientStartHex = 0xFFDA4453,
            gradientEndHex = 0xFF89216B,
            openingLine = "Okay, be honest—what song or artist was at the top of your playlist this year?",
            systemContext = "Roleplay: We are two friends comparing our favorite music, songs, and guilty-pleasure playlists."
        ),
        Scenario(
            id = "return_item",
            title = "Returning a Gadget",
            subtitle = "Defective item at the store",
            emoji = "📺",
            category = "Popular",
            gradientStartHex = 0xFF0F2027,
            gradientEndHex = 0xFF2C5364,
            openingLine = "Hi there, customer service! Looks like you brought something back—what seems to be the issue?",
            systemContext = "Roleplay: You are a polite store clerk at an electronics shop. The user wants to return or exchange a faulty item."
        ),
        Scenario(
            id = "airport_customs",
            title = "Airport Immigration",
            subtitle = "Smooth border control",
            emoji = "✈️",
            category = "Popular",
            gradientStartHex = 0xFF1D4350,
            gradientEndHex = 0xFFA43931,
            openingLine = "Next please! Passport and boarding pass. What is the purpose of your visit?",
            systemContext = "Roleplay: You are an airport border control officer asking standard travel questions (stay duration, hotel, purpose)."
        ),
        Scenario(
            id = "small_talk",
            title = "Weekend Plans",
            subtitle = "Casual everyday chat",
            emoji = "🌤️",
            category = "Popular",
            gradientStartHex = 0xFF4568DC,
            gradientEndHex = 0xFFB06AB3,
            openingLine = "Finally almost the weekend! Got anything fun planned, or just catching up on sleep?",
            systemContext = "Roleplay: Casual friendly small talk between coworkers or neighbors about weekend plans and hobbies."
        )
    )

    val courseUnits = listOf(
        CourseUnit(
            number = 1,
            title = "Everyday Essentials",
            level = "Beginner (A2)",
            lessons = listOf(
                CourseLesson(
                    id = "u1_l1",
                    title = "Introduce yourself naturally",
                    emoji = "👋",
                    objective = "Practice introducing your name, job, and hobbies without sounding robotic.",
                    openingLine = "Hey! I don't think we've met yet. What's your name and what do you do?"
                ),
                CourseLesson(
                    id = "u1_l2",
                    title = "Talk about your daily routine",
                    emoji = "⏰",
                    objective = "Describe your typical morning, work shift, or evening habits using present simple.",
                    openingLine = "Are you more of a morning person or a night owl? Walk me through your typical day!"
                )
            )
        ),
        CourseUnit(
            number = 2,
            title = "Tell me what happened",
            level = "Intermediate (B1)",
            lessons = listOf(
                CourseLesson(
                    id = "u2_l1",
                    title = "Tell a short past event",
                    emoji = "🛍️",
                    objective = "Practice narrating a short story in the past simple tense with clear sequence words.",
                    openingLine = "Tell me about something interesting or funny that happened to you recently!"
                ),
                CourseLesson(
                    id = "u2_l2",
                    title = "Say what did not happen",
                    emoji = "🙅",
                    objective = "Practice negative past tense ('didn't', 'wasn't able to') when plans change.",
                    openingLine = "Did everything go as planned yesterday, or did something not work out?"
                ),
                CourseLesson(
                    id = "u2_l3",
                    title = "Build a short story",
                    emoji = "📖",
                    objective = "Combine past simple and past continuous ('was doing... when...') smoothly.",
                    openingLine = "Let's tell a quick story. Start with where you were and what you were doing when something unexpected happened."
                )
            )
        ),
        CourseUnit(
            number = 3,
            title = "Expressing Opinions",
            level = "Upper-Intermediate (B2)",
            lessons = listOf(
                CourseLesson(
                    id = "u3_l1",
                    title = "Agree & disagree politely",
                    emoji = "⚖️",
                    objective = "Use phrases like 'I see your point, however...' and 'To be honest...'.",
                    openingLine = "Some people think AI will replace all office jobs within five years. What's your take?"
                ),
                CourseLesson(
                    id = "u3_l2",
                    title = "Explain a technical concept simply",
                    emoji = "🔧",
                    objective = "Break down a complex tool, system, or hobby so anyone can understand it.",
                    openingLine = "Pick something you know really well from work or a hobby, and explain it to me like I'm a total beginner."
                )
            )
        )
    )
}
